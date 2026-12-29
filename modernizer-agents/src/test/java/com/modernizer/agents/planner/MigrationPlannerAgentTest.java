package com.modernizer.agents.planner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.StepStrategy;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MigrationPlannerAgentTest {

    private static final String VALID_PLAN_JSON = """
            {
              "orderedSteps": [
                {
                  "order": 1,
                  "title": "Upgrade pom.xml to Java 21 and Spring Boot 3.4",
                  "strategy": "OPENREWRITE_RECIPE",
                  "targetRecipeOrPrompt": "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4",
                  "targetFiles": ["pom.xml"]
                },
                {
                  "order": 2,
                  "title": "Migrate javax namespace imports to jakarta",
                  "strategy": "OPENREWRITE_RECIPE",
                  "targetRecipeOrPrompt": "org.openrewrite.java.migrate.UpgradeToJava21",
                  "targetFiles": [
                    "src/main/java/com/legacy/employee/model/Employee.java",
                    "src/main/java/com/legacy/employee/controller/EmployeeController.java"
                  ]
                },
                {
                  "order": 3,
                  "title": "Migrate SecurityConfig to SecurityFilterChain",
                  "strategy": "AI_SEMANTIC_REFACTOR",
                  "targetRecipeOrPrompt": "Replace WebSecurityConfigurerAdapter with SecurityFilterChain and UserDetailsService beans",
                  "targetFiles": ["src/main/java/com/legacy/employee/config/SecurityConfig.java"]
                }
              ]
            }
            """;

    @Test
    void plansOrderedMigrationStepsFromMockManifest() {
        ChatModel chatModel = stubChatModel(VALID_PLAN_JSON);
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        MigrationPlan plan = planner.plan(manifest);

        assertEquals(3, plan.orderedSteps().size());
        assertEquals(1, plan.orderedSteps().get(0).order());
        assertEquals(StepStrategy.OPENREWRITE_RECIPE, plan.orderedSteps().get(0).strategy());
        assertEquals(List.of("pom.xml"), plan.orderedSteps().get(0).targetFiles());
        assertEquals(StepStrategy.AI_SEMANTIC_REFACTOR, plan.orderedSteps().get(2).strategy());
        assertEquals(
                List.of("src/main/java/com/legacy/employee/config/SecurityConfig.java"),
                plan.orderedSteps().get(2).targetFiles()
        );

        ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(1)).call(promptCaptor.capture());
        String sentPrompt = promptCaptor.getValue().getContents();
        assertTrue(sentPrompt.contains("2.7.18"));
        assertTrue(sentPrompt.contains("WebSecurityConfigurerAdapter"));
        assertTrue(sentPrompt.contains("javax.persistence.*"));
    }

    @Test
    void extractsPlanFromMarkdownFencedResponseWithProseInSingleCall() {
        String noisyResponse = """
                Sure! Here is your dependency-ordered migration plan:

                ```json
                %s
                ```

                Let me know if you want me to adjust any step.
                """.formatted(VALID_PLAN_JSON);
        ChatModel chatModel = stubChatModel(noisyResponse);
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        MigrationPlan plan = planner.plan(manifest);

        assertEquals(3, plan.orderedSteps().size());
        assertEquals(StepStrategy.OPENREWRITE_RECIPE, plan.orderedSteps().get(0).strategy());
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void retriesOnceWhenFirstResponseHasMalformedJson() {
        ChatModel chatModel = stubChatModel("{ \"orderedSteps\": [ broken json", VALID_PLAN_JSON);
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        MigrationPlan plan = planner.plan(manifest);

        assertEquals(3, plan.orderedSteps().size());
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void failsAfterBoundedRetriesOnPersistentlyInvalidJson() {
        ChatModel chatModel = stubChatModel("not json at all", "{ still invalid");
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        assertThrows(IllegalStateException.class, () -> planner.plan(manifest));
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void normalizesStepsIntoAscendingOrder() {
        String outOfOrderJson = """
                {
                  "orderedSteps": [
                    {
                      "order": 3,
                      "title": "Semantic security rewrite",
                      "strategy": "AI_SEMANTIC_REFACTOR",
                      "targetRecipeOrPrompt": "SecurityFilterChain",
                      "targetFiles": ["SecurityConfig.java"]
                    },
                    {
                      "order": 1,
                      "title": "POM upgrade",
                      "strategy": "OPENREWRITE_RECIPE",
                      "targetRecipeOrPrompt": "UpgradeSpringBoot_3_4",
                      "targetFiles": ["pom.xml"]
                    }
                  ]
                }
                """;
        ChatModel chatModel = stubChatModel(outOfOrderJson);
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        MigrationPlan plan = planner.plan(manifest);

        assertEquals(List.of(1, 3), plan.orderedSteps().stream().map(step -> step.order()).toList());
    }

    @Test
    void rejectsNullManifest() {
        ChatModel chatModel = mock(ChatModel.class);
        MigrationPlannerAgent planner = new MigrationPlannerAgent(ChatClient.builder(chatModel), new ObjectMapper());

        assertThrows(NullPointerException.class, () -> planner.plan(null));
    }

    @Test
    void recordsTokenUsageAcrossPlannerCalls() {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(300);
        when(usage.getCompletionTokens()).thenReturn(140);
        when(usage.getTotalTokens()).thenReturn(440);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("qwen2.5-coder:7b")
                .usage(usage)
                .build();
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage(VALID_PLAN_JSON))), metadata)
        );
        LlmUsageTracker tracker = new LlmUsageTracker();
        MigrationPlannerAgent planner = new MigrationPlannerAgent(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                tracker
        );
        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));

        planner.plan(manifest);

        LlmUsageTracker.LlmUsageSnapshot snapshot = tracker.snapshot();
        assertEquals(1, snapshot.callCount());
        assertEquals(300, snapshot.promptTokens());
        assertEquals(140, snapshot.completionTokens());
        assertEquals(440, snapshot.totalTokens());
        assertEquals("MigrationPlannerAgent", snapshot.calls().get(0).agentName());
        assertEquals("qwen2.5-coder:7b", snapshot.calls().get(0).model());
    }

    private static ChatModel stubChatModel(String firstResponse, String... additionalResponses) {
        ChatModel chatModel = mock(ChatModel.class);
        ChatResponse first = response(firstResponse);
        if (additionalResponses.length == 0) {
            when(chatModel.call(any(Prompt.class))).thenReturn(first);
        } else {
            ChatResponse[] rest = new ChatResponse[additionalResponses.length];
            for (int i = 0; i < additionalResponses.length; i++) {
                rest[i] = response(additionalResponses[i]);
            }
            when(chatModel.call(any(Prompt.class))).thenReturn(first, rest);
        }
        return chatModel;
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }
}
