package com.modernizer.refactor.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiRefactorAgentTest {

    private static final String SECURITY_FILE_PATH = "src/main/java/com/legacy/employee/config/SecurityConfig.java";

    private static final String LEGACY_SECURITY_CONFIG = """
            package com.legacy.employee.config;

            import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;

            public class SecurityConfig extends WebSecurityConfigurerAdapter {
            }
            """;

    private static final String FIXED_SECURITY_CONFIG = """
            package com.legacy.employee.config;

            import org.springframework.context.annotation.Bean;
            import org.springframework.context.annotation.Configuration;
            import org.springframework.security.config.Customizer;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;
            import org.springframework.security.web.SecurityFilterChain;

            @Configuration
            public class SecurityConfig {
                @Bean
                public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                    return http.httpBasic(Customizer.withDefaults()).build();
                }
            }
            """;

    @Test
    void buildsFocusedPromptWithTargetedCheatSheetAndProducesCodePatch() {
        String validJson = """
                {
                  "filePath": "%s",
                  "updatedFullFileContent": %s,
                  "explanation": "Migrated WebSecurityConfigurerAdapter to SecurityFilterChain bean."
                }
                """.formatted(SECURITY_FILE_PATH, quoteJson(FIXED_SECURITY_CONFIG));

        ChatModel chatModel = stubChatModel(validJson);
        AiRefactorAgent agent = new AiRefactorAgent(ChatClient.builder(chatModel), new ObjectMapper());

        CodePatch patch = agent.generatePatch(
                SECURITY_FILE_PATH,
                LEGACY_SECURITY_CONFIG,
                List.of(new CompilerError(SECURITY_FILE_PATH, 3, 72, "cannot find symbol: class WebSecurityConfigurerAdapter")),
                List.of(),
                "Migrate SecurityConfig to Spring Security 6"
        );

        assertEquals(SECURITY_FILE_PATH, patch.filePath());
        assertTrue(patch.updatedFullFileContent().contains("SecurityFilterChain"));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(1)).call(captor.capture());
        String sentPrompt = captor.getValue().getContents();
        assertTrue(sentPrompt.contains("SecurityFilterChain"));
        assertTrue(sentPrompt.contains("cannot find symbol: class WebSecurityConfigurerAdapter"));
        assertFalse(sentPrompt.contains("sun.misc.BASE64Encoder"));
    }

    @Test
    void extractsFencedJsonAndStripsJavaFenceFromPatchContentInSingleCall() {
        String fencedJava = "```java\n" + FIXED_SECURITY_CONFIG + "\n```";
        String noisyResponse = """
                Here is the repaired file:

                ```json
                {
                  "filePath": "SecurityConfig.java",
                  "updatedFullFileContent": %s,
                  "explanation": "Replaced legacy adapter."
                }
                ```
                """.formatted(quoteJson(fencedJava));

        ChatModel chatModel = stubChatModel(noisyResponse);
        AiRefactorAgent agent = new AiRefactorAgent(ChatClient.builder(chatModel), new ObjectMapper());

        CodePatch patch = agent.generatePatch(
                SECURITY_FILE_PATH,
                LEGACY_SECURITY_CONFIG,
                List.of(),
                List.of(),
                null
        );

        // Filename-only path from 7B model is normalized back to exact requested relative path
        assertEquals(SECURITY_FILE_PATH, patch.filePath());
        assertFalse(patch.updatedFullFileContent().contains("```"));
        assertTrue(patch.updatedFullFileContent().startsWith("package com.legacy.employee.config;"));
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void retriesOnceOnInvalidJsonAndFailsAfterTwoInvalidAttempts() {
        String validJson = """
                {
                  "filePath": "%s",
                  "updatedFullFileContent": %s,
                  "explanation": "Recovered on retry."
                }
                """.formatted(SECURITY_FILE_PATH, quoteJson(FIXED_SECURITY_CONFIG));

        ChatModel recoveringModel = stubChatModel("not valid json", validJson);
        AiRefactorAgent recoveringAgent = new AiRefactorAgent(ChatClient.builder(recoveringModel), new ObjectMapper());
        CodePatch recovered = recoveringAgent.generatePatch(
                SECURITY_FILE_PATH, LEGACY_SECURITY_CONFIG, List.of(), List.of(), null);
        assertTrue(recovered.updatedFullFileContent().contains("SecurityFilterChain"));
        verify(recoveringModel, times(2)).call(any(Prompt.class));

        ChatModel failingModel = stubChatModel(
                "{ broken",
                """
                {"filePath":"UnrelatedOtherFile.java","updatedFullFileContent":"class X {}","explanation":"wrong file"}
                """
        );
        AiRefactorAgent failingAgent = new AiRefactorAgent(ChatClient.builder(failingModel), new ObjectMapper());
        assertThrows(
                IllegalStateException.class,
                () -> failingAgent.generatePatch(SECURITY_FILE_PATH, LEGACY_SECURITY_CONFIG, List.of(), List.of(), null)
        );
        verify(failingModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void repairFileFiltersContainerErrorsAndWritesPatchedFileSafely(@TempDir Path workspaceDir) throws Exception {
        Path targetFile = workspaceDir.resolve(SECURITY_FILE_PATH);
        Files.createDirectories(targetFile.getParent());
        Files.writeString(targetFile, LEGACY_SECURITY_CONFIG);

        String validJson = """
                {
                  "filePath": "%s",
                  "updatedFullFileContent": %s,
                  "explanation": "Fixed SecurityConfig."
                }
                """.formatted(SECURITY_FILE_PATH, quoteJson(FIXED_SECURITY_CONFIG));

        ChatModel chatModel = stubChatModel(validJson);
        AiRefactorAgent agent = new AiRefactorAgent(ChatClient.builder(chatModel), new ObjectMapper());

        TestRunResult runResult = new TestRunResult(
                false,
                false,
                5,
                0,
                1200L,
                List.of(
                        new CompilerError("/workspace/" + SECURITY_FILE_PATH, 5, 36, "cannot find symbol: WebSecurityConfigurerAdapter"),
                        new CompilerError("/workspace/src/main/java/com/legacy/employee/model/Employee.java", 3, 8, "package javax.persistence does not exist")
                ),
                List.of(new TestFailure("EmployeeControllerTest", "loadsContext", "Failed to load ApplicationContext", "trace"))
        );

        CodePatch patch = agent.repairFile(workspaceDir, SECURITY_FILE_PATH, runResult, "Fix compilation");

        assertEquals(FIXED_SECURITY_CONFIG, Files.readString(targetFile));
        assertEquals(SECURITY_FILE_PATH, patch.filePath());

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String sentPrompt = captor.getValue().getContents();
        assertTrue(sentPrompt.contains("cannot find symbol: WebSecurityConfigurerAdapter"));
        assertFalse(sentPrompt.contains("package javax.persistence does not exist"));

        assertThrows(
                IllegalArgumentException.class,
                () -> agent.applyPatch(workspaceDir, new CodePatch("../outside.java", "class Escape {}", "bad"))
        );
    }

    @Test
    void recordsTokenUsageAndModelInUsageTracker() {
        String validJson = """
                {
                  "filePath": "%s",
                  "updatedFullFileContent": %s,
                  "explanation": "Fixed SecurityConfig."
                }
                """.formatted(SECURITY_FILE_PATH, quoteJson(FIXED_SECURITY_CONFIG));
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(210);
        when(usage.getCompletionTokens()).thenReturn(95);
        when(usage.getTotalTokens()).thenReturn(305);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("qwen2.5-coder:7b")
                .usage(usage)
                .build();
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage(validJson))), metadata)
        );
        LlmUsageTracker tracker = new LlmUsageTracker();
        AiRefactorAgent agent = new AiRefactorAgent(ChatClient.builder(chatModel), new ObjectMapper(), tracker);

        agent.generatePatch(SECURITY_FILE_PATH, LEGACY_SECURITY_CONFIG, List.of(), List.of(), "Migrate");

        LlmUsageTracker.LlmUsageSnapshot snapshot = tracker.snapshot();
        assertEquals(1, snapshot.callCount());
        assertEquals(210, snapshot.promptTokens());
        assertEquals(95, snapshot.completionTokens());
        assertEquals(305, snapshot.totalTokens());
        assertEquals("AiRefactorAgent", snapshot.calls().get(0).agentName());
        assertEquals("qwen2.5-coder:7b", snapshot.calls().get(0).model());
    }

    private static ChatModel stubChatModel(String firstResponse, String... additionalResponses) {
        ChatModel chatModel = mock(ChatModel.class);
        ChatResponse first = toChatResponse(firstResponse);
        ChatResponse[] rest = new ChatResponse[additionalResponses.length];
        for (int i = 0; i < additionalResponses.length; i++) {
            rest[i] = toChatResponse(additionalResponses[i]);
        }
        when(chatModel.call(any(Prompt.class))).thenReturn(first, rest);
        return chatModel;
    }

    private static ChatResponse toChatResponse(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    private static String quoteJson(String text) {
        try {
            return new ObjectMapper().writeValueAsString(text);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
