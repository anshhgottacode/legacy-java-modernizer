package com.modernizer.agents.reviewer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.git.GitWorkspaceService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;

import java.util.concurrent.TimeUnit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layer 3 semantic reviewer that filters unified Git diffs to high-risk security,
 * configuration, and persistence files and asks Spring AI / Ollama to flag behavioral regressions.
 */
public class SemanticDiffReviewer {

    static final int MAX_FILE_DIFF_CHARS = 2_500;
    static final int MAX_TOTAL_DIFF_CHARS = 8_000;
    private static final int MAX_PARSE_ATTEMPTS = 2;

    private static final String SYSTEM_PROMPT = """
            You are a senior Java 21 and Spring Security 6 migration reviewer.
            Inspect unified Git diffs of security, configuration, and persistence files.
            Compare removed (-) lines directly against added (+) lines.

            Report a finding in "blockingRegressions" (with riskLevel = "HIGH") ONLY if the
            added (+) code is strictly less secure or loses a rule present in the removed (-) code:
            - An endpoint, route, or fallback rule became more permissive on '+' than on '-'.
            - A user role or authority became less privileged on '+' than on '-'.
            - A protection such as CSRF, authentication, or a security filter/annotation was
              active on '-' and removed or disabled on '+'.
            - A password, credential, or validation constraint was removed or weakened on '+'.

            Quote the exact changed code from the diff in each finding. Never output generic
            rule descriptions that do not appear in the diff.

            Report non-blocking concerns needing human confirmation in "warnings" (riskLevel = "MEDIUM").

            Do NOT report behavior-preserving modernization changes, including namespace renames,
            DSL migrations to SecurityFilterChain/UserDetailsService/requestMatchers, JUnit 5 syntax,
            or keeping CSRF disabled when the removed (-) lines already disabled CSRF.

            If the diff is behavior-preserving, return {"riskLevel":"LOW","blockingRegressions":[],"warnings":[]}.
            """;

    private static final Pattern MARKDOWN_FENCE_PATTERN =
            Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)\\s*```", Pattern.CASE_INSENSITIVE);
    private static final List<String> HIGH_RISK_DIR_SEGMENTS = List.of(
            "/security/", "/config/", "/model/", "/entity/", "/repository/"
    );
    private static final List<String> HIGH_RISK_JAVA_TOKENS = List.of(
            "security", "config", "auth", "filter", "repository", "entity"
    );

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final BeanOutputConverter<SemanticReviewResult> outputConverter;
    private final BiFunction<Path, String, String> fileDiffProvider;
    private final LlmUsageTracker usageTracker;

    public SemanticDiffReviewer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            GitWorkspaceService gitWorkspaceService
    ) {
        this(
                chatClientBuilder,
                objectMapper,
                Objects.requireNonNull(gitWorkspaceService, "gitWorkspaceService must not be null")::diffFromBaseline,
                null
        );
    }

    public SemanticDiffReviewer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            GitWorkspaceService gitWorkspaceService,
            LlmUsageTracker usageTracker
    ) {
        this(
                chatClientBuilder,
                objectMapper,
                Objects.requireNonNull(gitWorkspaceService, "gitWorkspaceService must not be null")::diffFromBaseline,
                usageTracker
        );
    }

    public SemanticDiffReviewer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            BiFunction<Path, String, String> fileDiffProvider
    ) {
        this(chatClientBuilder, objectMapper, fileDiffProvider, null);
    }

    public SemanticDiffReviewer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            BiFunction<Path, String, String> fileDiffProvider,
            LlmUsageTracker usageTracker
    ) {
        this.chatClient = Objects.requireNonNull(chatClientBuilder, "chatClientBuilder must not be null").build();
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.outputConverter = new BeanOutputConverter<>(SemanticReviewResult.class, this.objectMapper);
        this.fileDiffProvider = Objects.requireNonNull(fileDiffProvider, "fileDiffProvider must not be null");
        this.usageTracker = usageTracker;
    }

    /**
     * Reviews high-risk changed files in {@code repoPath}. Skips the LLM call entirely
     * when no high-risk files changed or all filtered diffs are blank.
     */
    public SemanticReviewResult review(Path repoPath, List<String> changedFiles) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        if (changedFiles == null || changedFiles.isEmpty()) {
            return SemanticReviewResult.clean();
        }

        String combinedDiff = buildFilteredDiff(repoPath, changedFiles);
        if (combinedDiff.isBlank()) {
            return SemanticReviewResult.clean();
        }

        String basePrompt = """
                Review these high-risk migration diffs for behavioral regressions:

                %s

                %s
                """.formatted(combinedDiff, outputConverter.getFormat());

        String prompt = basePrompt;
        RuntimeException lastError = null;

        for (int attempt = 1; attempt <= MAX_PARSE_ATTEMPTS; attempt++) {
            try {
                long startNanos = System.nanoTime();
                ChatResponse response = chatClient.prompt()
                        .system(SYSTEM_PROMPT)
                        .user(prompt)
                        .call()
                        .chatResponse();
                String rawResponse = extractContentAndRecord(response, startNanos);

                SemanticReviewResult parsed = parseResult(rawResponse);
                SemanticReviewResult reconciled = reconcileBaselineFacts(parsed, combinedDiff);
                return normalizeRiskLevel(reconciled);
            } catch (RuntimeException ex) {
                lastError = ex;
                prompt = """
                        %s

                        Your previous response could not be parsed as valid JSON (%s).
                        Respond ONLY with raw JSON matching the schema—no markdown fences or commentary.
                        """.formatted(basePrompt, ex.getMessage());
            }
        }

        String detail = lastError == null || lastError.getMessage() == null
                ? "unknown error"
                : lastError.getMessage();
        return new SemanticReviewResult(
                RiskLevel.MEDIUM,
                List.of(),
                List.of("Semantic diff review unavailable (manual check required): " + detail)
        );
    }

    static boolean isHighRiskPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return false;
        }
        String normalized = ReviewerAgent.normalizePath(rawPath).toLowerCase(Locale.ROOT);
        if (normalized.startsWith("src/main/resources/")
                && (normalized.endsWith(".properties")
                || normalized.endsWith(".yml")
                || normalized.endsWith(".yaml"))) {
            return true;
        }
        if (!normalized.endsWith(".java") || normalized.startsWith("src/test/")) {
            return false;
        }
        String slashPrefixed = "/" + normalized;
        for (String segment : HIGH_RISK_DIR_SEGMENTS) {
            if (slashPrefixed.contains(segment)) {
                return true;
            }
        }
        int lastSlash = normalized.lastIndexOf('/');
        String fileName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        for (String token : HIGH_RISK_JAVA_TOKENS) {
            if (fileName.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private String buildFilteredDiff(Path repoPath, List<String> changedFiles) {
        List<String> highRiskFiles = changedFiles.stream()
                .filter(Objects::nonNull)
                .map(ReviewerAgent::normalizePath)
                .filter(SemanticDiffReviewer::isHighRiskPath)
                .distinct()
                .sorted()
                .toList();

        if (highRiskFiles.isEmpty()) {
            return "";
        }

        StringBuilder combined = new StringBuilder();
        List<String> sections = new ArrayList<>();
        for (String file : highRiskFiles) {
            String diff = fileDiffProvider.apply(repoPath, file);
            if (diff == null || diff.isBlank()) {
                continue;
            }
            String cappedFileDiff = truncate(diff.stripTrailing(), MAX_FILE_DIFF_CHARS);
            sections.add("=== FILE: " + file + " ===\n" + cappedFileDiff);
        }

        for (String section : sections) {
            int separatorLen = combined.isEmpty() ? 0 : 2;
            if (combined.length() + separatorLen + section.length() > MAX_TOTAL_DIFF_CHARS) {
                int remaining = MAX_TOTAL_DIFF_CHARS - combined.length() - separatorLen;
                if (remaining > 0) {
                    if (separatorLen > 0) {
                        combined.append("\n\n");
                    }
                    combined.append(truncate(section, remaining));
                }
                break;
            }
            if (separatorLen > 0) {
                combined.append("\n\n");
            }
            combined.append(section);
        }
        return combined.toString();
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
            usageTracker.record("SemanticDiffReviewer", model, promptTokens, completionTokens, totalTokens, durationMs);
        }
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    private SemanticReviewResult parseResult(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new IllegalStateException("Semantic reviewer returned an empty response");
        }
        try {
            SemanticReviewResult converted = outputConverter.convert(rawResponse);
            if (converted != null) {
                return converted;
            }
        } catch (RuntimeException ignored) {
            // Fall through to markdown-fence / JSON-object extraction for noisy local model outputs.
        }

        String sanitizedJson = extractJsonObject(rawResponse);
        try {
            SemanticReviewResult parsed = objectMapper.readValue(sanitizedJson, SemanticReviewResult.class);
            if (parsed == null) {
                throw new IllegalStateException("Parsed SemanticReviewResult was null");
            }
            return parsed;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid SemanticReviewResult JSON: " + ex.getOriginalMessage(), ex);
        }
    }

    private static SemanticReviewResult reconcileBaselineFacts(SemanticReviewResult parsed, String combinedDiff) {
        if (parsed.blockingRegressions().isEmpty() || !csrfAlreadyDisabledInBaseline(combinedDiff)) {
            return parsed;
        }
        List<String> remainingBlocks = new ArrayList<>();
        List<String> updatedWarnings = new ArrayList<>(parsed.warnings());
        for (String finding : parsed.blockingRegressions()) {
            String lower = finding.toLowerCase(Locale.ROOT);
            if (lower.contains("csrf") && lower.contains("disabl")) {
                updatedWarnings.add(finding + " (already disabled in baseline)");
            } else {
                remainingBlocks.add(finding);
            }
        }
        RiskLevel level = remainingBlocks.isEmpty() && parsed.riskLevel() == RiskLevel.HIGH
                ? RiskLevel.MEDIUM
                : parsed.riskLevel();
        return new SemanticReviewResult(level, remainingBlocks, updatedWarnings);
    }

    private static boolean csrfAlreadyDisabledInBaseline(String diff) {
        for (String line : diff.split("\\R")) {
            // Unified diff lines starting with '-' (removed) or ' ' (context) both existed in baseline.
            boolean inBaseline = (line.startsWith("-") && !line.startsWith("---")) || line.startsWith(" ");
            if (inBaseline) {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.contains("csrf") && lower.contains("disable")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static SemanticReviewResult normalizeRiskLevel(SemanticReviewResult parsed) {
        RiskLevel level = parsed.riskLevel();
        if (!parsed.blockingRegressions().isEmpty()) {
            level = RiskLevel.HIGH;
        } else if (!parsed.warnings().isEmpty() && level == RiskLevel.LOW) {
            level = RiskLevel.MEDIUM;
        }
        return new SemanticReviewResult(level, parsed.blockingRegressions(), parsed.warnings());
    }

    private static String extractJsonObject(String rawResponse) {
        Matcher fenceMatcher = MARKDOWN_FENCE_PATTERN.matcher(rawResponse);
        String candidate = fenceMatcher.find() ? fenceMatcher.group(1) : rawResponse;
        int firstBrace = candidate.indexOf('{');
        int lastBrace = candidate.lastIndexOf('}');
        if (firstBrace < 0 || lastBrace < firstBrace) {
            throw new IllegalStateException("No JSON object boundaries found in semantic reviewer response");
        }
        return candidate.substring(firstBrace, lastBrace + 1).trim();
    }

    private static String truncate(String text, int maxChars) {
        String marker = "\n... [diff truncated]";
        if (text.length() <= maxChars) {
            return text;
        }
        int keep = Math.max(0, maxChars - marker.length());
        return keep == 0 ? text.substring(0, maxChars) : text.substring(0, keep) + marker;
    }
}
