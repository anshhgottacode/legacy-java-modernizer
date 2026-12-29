package com.modernizer.agents.planner;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Planner agent that converts a static {@link MigrationManifest} into a
 * dependency-ordered {@link MigrationPlan} using Spring AI and Ollama.
 */
@Service
public class MigrationPlannerAgent {

    private static final String SYSTEM_PROMPT = """
            You are a senior Java 21 and Spring Boot 3.4 migration architect.
            Given a JSON MigrationManifest describing a legacy Java 8 / Spring Boot 2.x repository,
            produce a dependency-ordered MigrationPlan with sequential step numbers starting at 1.

            Planning rules:
            1. Order steps by dependency:
               - First: pom.xml build/parent/Java version upgrades.
               - Second: mechanical namespace and API migrations (e.g., javax.* -> jakarta.*).
               - Third: semantic code rewrites (e.g., WebSecurityConfigurerAdapter -> SecurityFilterChain, removed JDK 8 APIs).
            2. Choose StepStrategy carefully:
               - Use OPENREWRITE_RECIPE for pom.xml upgrades and mechanical javax -> jakarta migrations.
                 Use ONLY these exact verified OpenRewrite recipe IDs (never invent recipe names;
                 UpgradeSpringBoot_3_4 already includes javax -> jakarta migration):
                 - org.openrewrite.java.migrate.UpgradeToJava21
                 - org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4
               - Use AI_SEMANTIC_REFACTOR for security config, deprecated behavioral changes, or removed JDK APIs.
            3. Populate targetFiles using the exact file paths from the manifest issues.
            4. Keep targetRecipeOrPrompt concise and actionable.
            """;

    private static final int MAX_PARSE_ATTEMPTS = 2;
    private static final Pattern MARKDOWN_FENCE_PATTERN =
            Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)\\s*```", Pattern.CASE_INSENSITIVE);

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final BeanOutputConverter<MigrationPlan> outputConverter;
    private final LlmUsageTracker usageTracker;

    public MigrationPlannerAgent(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        this(chatClientBuilder, objectMapper, (LlmUsageTracker) null);
    }

    @Autowired
    public MigrationPlannerAgent(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            ObjectProvider<LlmUsageTracker> usageTrackerProvider
    ) {
        this(
                chatClientBuilder,
                objectMapper,
                usageTrackerProvider == null ? null : usageTrackerProvider.getIfAvailable()
        );
    }

    public MigrationPlannerAgent(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            LlmUsageTracker usageTracker
    ) {
        this.chatClient = Objects.requireNonNull(chatClientBuilder, "chatClientBuilder must not be null").build();
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.outputConverter = new BeanOutputConverter<>(MigrationPlan.class, this.objectMapper);
        this.usageTracker = usageTracker;
    }

    /**
     * Generates an ordered migration plan from the scanned repository manifest,
     * falling back to markdown-fence JSON extraction and a single repair retry if needed.
     */
    public MigrationPlan plan(MigrationManifest manifest) {
        Objects.requireNonNull(manifest, "manifest must not be null");
        String manifestJson = serializeManifest(manifest);
        String basePrompt = """
                Create a MigrationPlan for this scanned repository manifest:

                %s

                %s
                """.formatted(manifestJson, outputConverter.getFormat());

        String prompt = basePrompt;
        RuntimeException lastError = null;

        for (int attempt = 1; attempt <= MAX_PARSE_ATTEMPTS; attempt++) {
            long startNanos = System.nanoTime();
            ChatResponse response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(prompt)
                    .call()
                    .chatResponse();
            String rawResponse = extractContentAndRecord(response, startNanos);

            try {
                MigrationPlan plan = parsePlan(rawResponse);
                return normalizeOrder(plan);
            } catch (RuntimeException ex) {
                lastError = ex;
                prompt = """
                        %s

                        Your previous response could not be parsed as valid JSON (%s).
                        Respond ONLY with raw JSON matching the schema—no markdown fences or commentary.
                        """.formatted(basePrompt, ex.getMessage());
            }
        }

        throw new IllegalStateException(
                "Migration planner failed to produce a valid MigrationPlan after " + MAX_PARSE_ATTEMPTS + " attempts",
                lastError
        );
    }

    private String extractContentAndRecord(ChatResponse response, long startNanos) {
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        if (usageTracker != null && response != null) {
            ChatResponseMetadata metadata = response.getMetadata();
            Usage usage = metadata == null ? null : metadata.getUsage();
            int promptTokens = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
            int completionTokens = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
            int totalTokens = usage == null || usage.getTotalTokens() == null ? 0 : usage.getTotalTokens();
            String model = metadata == null ? null : metadata.getModel();
            usageTracker.record("MigrationPlannerAgent", model, promptTokens, completionTokens, totalTokens, durationMs);
        }
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    private MigrationPlan parsePlan(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new IllegalStateException("Migration planner returned an empty response");
        }
        try {
            MigrationPlan converted = outputConverter.convert(rawResponse);
            if (converted != null) {
                return converted;
            }
        } catch (RuntimeException ignored) {
            // Fall through to markdown-fence / JSON-object extraction for noisy local model outputs.
        }

        String sanitizedJson = extractJsonObject(rawResponse);
        try {
            MigrationPlan parsed = objectMapper.readValue(sanitizedJson, MigrationPlan.class);
            if (parsed == null) {
                throw new IllegalStateException("Parsed MigrationPlan was null");
            }
            return parsed;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid MigrationPlan JSON: " + ex.getOriginalMessage(), ex);
        }
    }

    static String extractJsonObject(String rawResponse) {
        Matcher fenceMatcher = MARKDOWN_FENCE_PATTERN.matcher(rawResponse);
        String candidate = fenceMatcher.find() ? fenceMatcher.group(1) : rawResponse;

        int firstBrace = candidate.indexOf('{');
        int lastBrace = candidate.lastIndexOf('}');
        if (firstBrace < 0 || lastBrace < firstBrace) {
            throw new IllegalStateException("No JSON object boundaries found in planner response");
        }
        return candidate.substring(firstBrace, lastBrace + 1).trim();
    }

    private static MigrationPlan normalizeOrder(MigrationPlan plan) {
        List<MigrationStep> sorted = plan.orderedSteps().stream()
                .sorted(Comparator.comparingInt(MigrationStep::order))
                .toList();
        return new MigrationPlan(sorted);
    }

    private String serializeManifest(MigrationManifest manifest) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(manifest);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize MigrationManifest to JSON", ex);
        }
    }
}
