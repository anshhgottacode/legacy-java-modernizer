package com.modernizer.agents.reviewer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.RiskLevel;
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

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SemanticDiffReviewerTest {

    private static final String SECURITY_FILE = "src/main/java/com/example/config/SecurityConfig.java";
    private static final String CONTROLLER_FILE = "src/main/java/com/example/controller/EmployeeController.java";
    private static final String TEST_FILE = "src/test/java/com/example/config/SecurityConfigTest.java";

    @TempDir
    Path tempDir;

    @Test
    void skipsLlmWhenOnlyLowRiskFilesChanged() {
        ChatModel chatModel = mock(ChatModel.class);
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> {
                    throw new AssertionError("Diff provider must not be called for low-risk files");
                }
        );

        SemanticReviewResult result = reviewer.review(tempDir, List.of(CONTROLLER_FILE, TEST_FILE, "pom.xml"));

        assertEquals(RiskLevel.LOW, result.riskLevel());
        assertTrue(result.blockingRegressions().isEmpty());
        assertTrue(result.warnings().isEmpty());
        // ChatClient.Builder reads default options at construction, so verify call() was never invoked.
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void filtersOnlyHighRiskDiffsAndNormalizesBlockingRegressionToHighRisk() {
        String noisyJson = """
                Here is my review:
                ```json
                {
                  "riskLevel": "LOW",
                  "blockingRegressions": ["Role downgraded from ADMIN to USER in SecurityConfig.java"],
                  "warnings": []
                }
                ```
                """;
        ChatModel chatModel = stubChatModel(noisyJson);
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> """
                        - .roles("ADMIN")
                        + .roles("USER")
                        """
        );

        SemanticReviewResult result = reviewer.review(
                tempDir,
                List.of(CONTROLLER_FILE, "src\\main\\java\\com\\example\\config\\SecurityConfig.java")
        );

        assertEquals(RiskLevel.HIGH, result.riskLevel());
        assertEquals(1, result.blockingRegressions().size());
        assertTrue(result.blockingRegressions().getFirst().contains("ADMIN to USER"));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(1)).call(captor.capture());
        String sent = captor.getValue().getContents();
        assertTrue(sent.contains(SECURITY_FILE));
        assertTrue(sent.contains("ADMIN"));
        assertTrue(!sent.contains(CONTROLLER_FILE));
    }

    @Test
    void retriesOnceOnMalformedJsonAndBumpsRiskWhenWarningsPresent() {
        String validWarningJson = """
                {
                  "riskLevel": "LOW",
                  "blockingRegressions": [],
                  "warnings": ["Check spring.jpa.open-in-view default change"]
                }
                """;
        ChatModel chatModel = stubChatModel("not json", validWarningJson);
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> "+ spring.jpa.open-in-view=false"
        );

        SemanticReviewResult result = reviewer.review(tempDir, List.of("src/main/resources/application.properties"));

        assertEquals(RiskLevel.MEDIUM, result.riskLevel());
        assertTrue(result.blockingRegressions().isEmpty());
        assertEquals(List.of("Check spring.jpa.open-in-view default change"), result.warnings());
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void failsSafeToMediumWarningWhenLlmConsistentlyFails() {
        ChatModel chatModel = stubChatModel("{ broken", "still broken");
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> "- .authenticated()\n+ .permitAll()"
        );

        SemanticReviewResult result = reviewer.review(tempDir, List.of(SECURITY_FILE));

        assertEquals(RiskLevel.MEDIUM, result.riskLevel());
        assertTrue(result.blockingRegressions().isEmpty());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warnings().getFirst().contains("manual check required"));
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void truncatesOversizedDiffPerFileBeforeCallingLlm() {
        ChatModel chatModel = stubChatModel("""
                {"riskLevel": "LOW", "blockingRegressions": [], "warnings": []}
                """);
        String hugeDiff = "+" + "a".repeat(SemanticDiffReviewer.MAX_FILE_DIFF_CHARS + 1_000);
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> hugeDiff
        );

        reviewer.review(tempDir, List.of(SECURITY_FILE));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(1)).call(captor.capture());
        String sent = captor.getValue().getContents();
        int fileHeaderIdx = sent.indexOf("=== FILE: " + SECURITY_FILE + " ===");
        assertTrue(fileHeaderIdx >= 0);
        String diffSection = sent.substring(fileHeaderIdx);
        int markerIdx = diffSection.indexOf("[diff truncated]");
        assertTrue(markerIdx >= 0);
        long retainedAChars = diffSection.substring(0, markerIdx).chars().filter(ch -> ch == 'a').count();
        assertTrue(retainedAChars <= SemanticDiffReviewer.MAX_FILE_DIFF_CHARS,
                "Expected truncated diff payload <= " + SemanticDiffReviewer.MAX_FILE_DIFF_CHARS
                        + " chars, got " + retainedAChars);
    }

    @Test
    void downgradesFalsePositiveCsrfBlockOnlyWhenBaselineAlreadyDisabledCsrf() {
        ChatModel alreadyDisabledModel = stubChatModel("""
                {
                  "riskLevel": "HIGH",
                  "blockingRegressions": ["CSRF protection was disabled on '+'"],
                  "warnings": []
                }
                """);
        SemanticDiffReviewer alreadyDisabledReviewer = new SemanticDiffReviewer(
                ChatClient.builder(alreadyDisabledModel),
                new ObjectMapper(),
                (repo, file) -> """
                        - .csrf().disable()
                        + .csrf(csrf -> csrf.disable())
                        """
        );

        SemanticReviewResult downgraded = alreadyDisabledReviewer.review(tempDir, List.of(SECURITY_FILE));
        assertEquals(RiskLevel.MEDIUM, downgraded.riskLevel());
        assertTrue(downgraded.blockingRegressions().isEmpty());
        assertEquals(1, downgraded.warnings().size());
        assertTrue(downgraded.warnings().getFirst().contains("already disabled in baseline"));

        ChatModel newlyDisabledModel = stubChatModel("""
                {
                  "riskLevel": "HIGH",
                  "blockingRegressions": ["CSRF protection was disabled on '+'"],
                  "warnings": []
                }
                """);
        SemanticDiffReviewer newlyDisabledReviewer = new SemanticDiffReviewer(
                ChatClient.builder(newlyDisabledModel),
                new ObjectMapper(),
                (repo, file) -> """
                        - .authorizeRequests()
                        + .csrf(csrf -> csrf.disable())
                        + .authorizeHttpRequests()
                        """
        );

        SemanticReviewResult stillBlocked = newlyDisabledReviewer.review(tempDir, List.of(SECURITY_FILE));
        assertEquals(RiskLevel.HIGH, stillBlocked.riskLevel());
        assertEquals(1, stillBlocked.blockingRegressions().size());
        assertTrue(stillBlocked.warnings().isEmpty());

        SemanticReviewResult contextLineDowngraded = new SemanticDiffReviewer(
                ChatClient.builder(alreadyDisabledModel),
                new ObjectMapper(),
                (repo, file) -> """
                                 http.csrf().disable()
                               -     .authorizeRequests()
                               +     .authorizeHttpRequests()
                               """
        ).review(tempDir, List.of(SECURITY_FILE));
        assertEquals(RiskLevel.MEDIUM, contextLineDowngraded.riskLevel());
        assertTrue(contextLineDowngraded.blockingRegressions().isEmpty());
    }

    @Test
    void recognizesHighRiskPathsAcrossSecurityConfigPersistenceAndResources() {
        assertTrue(SemanticDiffReviewer.isHighRiskPath("src/main/java/com/app/config/SecurityConfig.java"));
        assertTrue(SemanticDiffReviewer.isHighRiskPath("src/main/java/com/app/AuditFilter.java"));
        assertTrue(SemanticDiffReviewer.isHighRiskPath("src/main/java/com/app/model/Employee.java"));
        assertTrue(SemanticDiffReviewer.isHighRiskPath("src/main/java/com/app/repository/OwnerRepository.java"));
        assertTrue(SemanticDiffReviewer.isHighRiskPath("src/main/resources/application.yml"));

        assertTrue(!SemanticDiffReviewer.isHighRiskPath("src/main/java/com/app/controller/EmployeeController.java"));
        assertTrue(!SemanticDiffReviewer.isHighRiskPath("src/test/java/com/app/config/SecurityConfigTest.java"));
        assertTrue(!SemanticDiffReviewer.isHighRiskPath("pom.xml"));
    }

    @Test
    void recordsTokenUsageWhenHighRiskDiffIsReviewed() {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(180);
        when(usage.getCompletionTokens()).thenReturn(60);
        when(usage.getTotalTokens()).thenReturn(240);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("qwen2.5-coder:7b")
                .usage(usage)
                .build();
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(
                        List.of(new Generation(new AssistantMessage(
                                "{\"riskLevel\":\"LOW\",\"blockingRegressions\":[],\"warnings\":[]}"
                        ))),
                        metadata
                )
        );
        LlmUsageTracker tracker = new LlmUsageTracker();
        SemanticDiffReviewer reviewer = new SemanticDiffReviewer(
                ChatClient.builder(chatModel),
                new ObjectMapper(),
                (repo, file) -> "- .authenticated()\n+ .authenticated()",
                tracker
        );

        SemanticReviewResult result = reviewer.review(tempDir, List.of(SECURITY_FILE));

        assertEquals(RiskLevel.LOW, result.riskLevel());
        LlmUsageTracker.LlmUsageSnapshot snapshot = tracker.snapshot();
        assertEquals(1, snapshot.callCount());
        assertEquals(180, snapshot.promptTokens());
        assertEquals(60, snapshot.completionTokens());
        assertEquals(240, snapshot.totalTokens());
        assertEquals("SemanticDiffReviewer", snapshot.calls().get(0).agentName());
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
