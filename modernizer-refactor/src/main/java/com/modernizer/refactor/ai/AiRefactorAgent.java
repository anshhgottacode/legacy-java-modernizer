package com.modernizer.refactor.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Focused single-file AI repair agent backed by Spring AI {@link ChatClient} and Ollama.
 * Sends only the target file, relevant compiler/test failures, and targeted Spring Boot 3 hints
 * so local 7B/3B models produce complete, compilable {@link CodePatch} replacements.
 */
@Service
public class AiRefactorAgent {

    private static final String SYSTEM_PROMPT = """
            You are a senior Java 21 and Spring Boot 3.4 repair engineer.
            You will receive ONE failing Java source file, its exact compiler errors or test failures,
            and concise migration rules.

            Hard rules:
            1. Return the COMPLETE, compilable updated file in updatedFullFileContent (never use '...' or placeholders).
            2. Preserve existing package declarations, behavior, security boundaries, and all @Test methods/assertions.
            3. Never delete failing @Test methods, add @Disabled/@Ignore, or relax security rules to permitAll().
            4. Keep filePath equal to the exact relative file path provided.
            """;

    private static final int MAX_PARSE_ATTEMPTS = 2;
    private static final Pattern CODE_FENCE_PATTERN =
            Pattern.compile("^```(?:java)?[ \\t]*\\R([\\s\\S]*?)\\R```\\s*$", Pattern.CASE_INSENSITIVE);

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final BeanOutputConverter<CodePatch> outputConverter;
    private final LlmUsageTracker usageTracker;

    public AiRefactorAgent(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        this(chatClientBuilder, objectMapper, (LlmUsageTracker) null);
    }

    @Autowired
    public AiRefactorAgent(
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

    public AiRefactorAgent(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            LlmUsageTracker usageTracker
    ) {
        this.chatClient = Objects.requireNonNull(chatClientBuilder, "chatClientBuilder must not be null").build();
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.outputConverter = new BeanOutputConverter<>(CodePatch.class, this.objectMapper);
        this.usageTracker = usageTracker;
    }

    /**
     * Generates a validated {@link CodePatch} for a single file without touching the filesystem.
     */
    public CodePatch generatePatch(
            String relativeFilePath,
            String currentFileContent,
            List<CompilerError> compilerErrors,
            List<TestFailure> testFailures,
            String migrationGuidance
    ) {
        String normalizedPath = normalizeRelativePath(relativeFilePath);
        Objects.requireNonNull(currentFileContent, "currentFileContent must not be null");
        List<CompilerError> safeCompilerErrors = compilerErrors == null ? List.of() : compilerErrors;
        List<TestFailure> safeTestFailures = testFailures == null ? List.of() : testFailures;

        String basePrompt = buildUserPrompt(
                normalizedPath,
                currentFileContent,
                safeCompilerErrors,
                safeTestFailures,
                migrationGuidance
        );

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
                CodePatch parsed = parsePatch(rawResponse);
                return validateAndNormalize(parsed, normalizedPath);
            } catch (RuntimeException ex) {
                lastError = ex;
                prompt = """
                        %s

                        Your previous response was invalid (%s).
                        Respond ONLY with raw JSON matching the CodePatch schema—no markdown fences or commentary.
                        """.formatted(basePrompt, ex.getMessage());
            }
        }

        throw new IllegalStateException(
                "AiRefactorAgent failed to produce a valid CodePatch for " + normalizedPath
                        + " after " + MAX_PARSE_ATTEMPTS + " attempts",
                lastError
        );
    }

    /**
     * Reads {@code relativeFilePath} inside {@code workspaceDir}, generates a targeted {@link CodePatch}
     * from matching failures in {@code testRunResult}, and writes the patched content back to disk.
     */
    public CodePatch repairFile(
            Path workspaceDir,
            String relativeFilePath,
            TestRunResult testRunResult,
            String migrationGuidance
    ) {
        Objects.requireNonNull(testRunResult, "testRunResult must not be null");
        String normalizedPath = normalizeRelativePath(relativeFilePath);
        Path targetFile = resolveSafeWorkspaceFile(workspaceDir, normalizedPath);
        if (!Files.isRegularFile(targetFile)) {
            throw new IllegalArgumentException("Target file does not exist in workspace: " + targetFile);
        }

        String currentContent = readUtf8(targetFile);
        List<CompilerError> relevantErrors = filterErrorsForFile(testRunResult.compilerErrors(), normalizedPath);
        List<TestFailure> relevantFailures = filterFailuresForFile(testRunResult.testFailures(), normalizedPath, relevantErrors);

        CodePatch patch = generatePatch(normalizedPath, currentContent, relevantErrors, relevantFailures, migrationGuidance);
        applyPatch(workspaceDir, patch);
        return patch;
    }

    /**
     * Writes a validated {@link CodePatch} to {@code workspaceDir} safely.
     */
    public Path applyPatch(Path workspaceDir, CodePatch patch) {
        Objects.requireNonNull(patch, "patch must not be null");
        String normalizedPath = normalizeRelativePath(patch.filePath());
        if (patch.updatedFullFileContent() == null || patch.updatedFullFileContent().isBlank()) {
            throw new IllegalArgumentException("CodePatch updatedFullFileContent must not be blank");
        }
        Path targetFile = resolveSafeWorkspaceFile(workspaceDir, normalizedPath);
        try {
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
            Files.writeString(targetFile, patch.updatedFullFileContent(), StandardCharsets.UTF_8);
            return targetFile;
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to write CodePatch to " + targetFile, ex);
        }
    }

    private String buildUserPrompt(
            String normalizedPath,
            String currentFileContent,
            List<CompilerError> compilerErrors,
            List<TestFailure> testFailures,
            String migrationGuidance
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("Target file: ").append(normalizedPath).append('\n');

        if (migrationGuidance != null && !migrationGuidance.isBlank()) {
            sb.append("\nTask guidance:\n").append(migrationGuidance.trim()).append('\n');
        }

        sb.append("\nRelevant Spring Boot 3 / Java 21 migration rules:\n");
        sb.append(MigrationCheatSheet.selectHints(currentFileContent, compilerErrors, testFailures)).append('\n');

        if (!compilerErrors.isEmpty()) {
            sb.append("\nCompiler errors:\n");
            for (CompilerError err : compilerErrors) {
                sb.append("- line ").append(err.lineNumber())
                        .append(":").append(err.columnNumber())
                        .append(" -> ").append(err.message()).append('\n');
            }
        }

        if (!testFailures.isEmpty()) {
            sb.append("\nTest failures:\n");
            for (TestFailure failure : testFailures) {
                sb.append("- ").append(failure.testClass()).append('#').append(failure.testMethod())
                        .append(": ").append(failure.message()).append('\n');
            }
        }

        sb.append("\nCurrent file content:\n```java\n").append(currentFileContent).append("\n```\n\n");
        sb.append(outputConverter.getFormat());
        return sb.toString();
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
            usageTracker.record("AiRefactorAgent", model, promptTokens, completionTokens, totalTokens, durationMs);
        }
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return null;
        }
        return response.getResult().getOutput().getText();
    }

    private CodePatch parsePatch(String rawResponse) {
        if (rawResponse == null || rawResponse.isBlank()) {
            throw new IllegalStateException("AiRefactorAgent returned an empty response");
        }
        try {
            CodePatch converted = outputConverter.convert(rawResponse);
            if (converted != null) {
                return converted;
            }
        } catch (RuntimeException ignored) {
            // Fall through to markdown-fence / JSON-object extraction for noisy local model outputs.
        }

        String sanitizedJson = extractJsonObject(rawResponse);
        try {
            CodePatch parsed = objectMapper.readValue(sanitizedJson, CodePatch.class);
            if (parsed == null) {
                throw new IllegalStateException("Parsed CodePatch was null");
            }
            return parsed;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid CodePatch JSON: " + ex.getOriginalMessage(), ex);
        }
    }

    static String extractJsonObject(String rawResponse) {
        int start = rawResponse.indexOf('{');
        if (start < 0) {
            throw new IllegalStateException("No JSON object boundaries found in repair response");
        }

        boolean inString = false;
        boolean escaped = false;
        int depth = 0;

        for (int i = start; i < rawResponse.length(); i++) {
            char ch = rawResponse.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return rawResponse.substring(start, i + 1).trim();
                }
            }
        }
        throw new IllegalStateException("No complete JSON object boundaries found in repair response");
    }

    private static CodePatch validateAndNormalize(CodePatch patch, String expectedRelativePath) {
        String content = stripOuterCodeFence(patch.updatedFullFileContent());
        if (content == null || content.isBlank()) {
            throw new IllegalStateException("CodePatch returned blank updatedFullFileContent");
        }

        String returnedPath = patch.filePath() == null ? "" : patch.filePath().replace('\\', '/').trim();
        String expectedFileName = Path.of(expectedRelativePath).getFileName().toString();
        if (!returnedPath.isEmpty()
                && !returnedPath.equals(expectedRelativePath)
                && !returnedPath.endsWith("/" + expectedRelativePath)
                && !returnedPath.equals(expectedFileName)) {
            throw new IllegalStateException(
                    "CodePatch targeted unexpected file '" + patch.filePath() + "' instead of '" + expectedRelativePath + "'"
            );
        }

        String explanation = patch.explanation() == null ? "" : patch.explanation().trim();
        return new CodePatch(expectedRelativePath, content, explanation);
    }

    private static String stripOuterCodeFence(String content) {
        if (content == null) {
            return null;
        }
        String trimmed = content.trim();
        Matcher matcher = CODE_FENCE_PATTERN.matcher(trimmed);
        return matcher.matches() ? matcher.group(1) : content;
    }

    private static List<CompilerError> filterErrorsForFile(List<CompilerError> allErrors, String normalizedPath) {
        String fileName = Path.of(normalizedPath).getFileName().toString();
        return allErrors.stream()
                .filter(error -> matchesErrorPath(error.filePath(), normalizedPath, fileName))
                .toList();
    }

    private static boolean matchesErrorPath(String errorPath, String normalizedRelativePath, String fileName) {
        if (errorPath == null || errorPath.isBlank()) {
            return false;
        }
        String normalizedError = errorPath.replace('\\', '/').trim();
        return normalizedError.equals(normalizedRelativePath)
                || normalizedError.endsWith("/" + normalizedRelativePath)
                || normalizedError.equals(fileName);
    }

    private static List<TestFailure> filterFailuresForFile(
            List<TestFailure> allFailures,
            String normalizedPath,
            List<CompilerError> relevantErrors
    ) {
        if (allFailures.isEmpty()) {
            return List.of();
        }
        String fileName = Path.of(normalizedPath).getFileName().toString();
        String simpleClassName = fileName.endsWith(".java")
                ? fileName.substring(0, fileName.length() - ".java".length())
                : fileName;

        List<TestFailure> matching = allFailures.stream()
                .filter(failure -> failure.testClass() != null
                        && (failure.testClass().endsWith("." + simpleClassName)
                        || failure.testClass().equals(simpleClassName)))
                .toList();
        if (!matching.isEmpty()) {
            return matching;
        }
        // Only pass cross-file test failures when the file itself has no direct compiler errors.
        return relevantErrors.isEmpty() ? allFailures : List.of();
    }

    private static String normalizeRelativePath(String relativeFilePath) {
        if (relativeFilePath == null || relativeFilePath.isBlank()) {
            throw new IllegalArgumentException("relativeFilePath must not be blank");
        }
        String normalized = relativeFilePath.replace('\\', '/').trim();
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        if (Path.of(normalized).isAbsolute()) {
            throw new IllegalArgumentException("relativeFilePath must be relative: " + relativeFilePath);
        }
        return normalized;
    }

    private static Path resolveSafeWorkspaceFile(Path workspaceDir, String normalizedRelativePath) {
        Objects.requireNonNull(workspaceDir, "workspaceDir must not be null");
        Path root = workspaceDir.toAbsolutePath().normalize();
        Path resolved = root.resolve(normalizedRelativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("Refusing path outside workspace: " + normalizedRelativePath);
        }
        return resolved;
    }

    private static String readUtf8(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read file " + file, ex);
        }
    }
}
