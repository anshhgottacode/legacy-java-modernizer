package com.modernizer.agents.orchestrator;

import com.modernizer.agents.orchestrator.MigrationOrchestratorService.RepairStep;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * {@link RepairStep} adapter connecting {@link MigrationOrchestratorService} to
 * {@link AiRefactorAgent} and {@link GitWorkspaceService}.
 */
public class AiRepairPipelineStep implements RepairStep {

    public static final int DEFAULT_MAX_FILES_PER_ATTEMPT = 3;
    private static final Logger log = LoggerFactory.getLogger(AiRepairPipelineStep.class);
    private static final String DEFAULT_GUIDANCE = "Fix Java 21 / Spring Boot 3.4 compilation and test failures.";
    private static final Pattern CLASS_RESOURCE_PATTERN =
            Pattern.compile("([a-zA-Z_][a-zA-Z0-9_/]*)\\.class");
    private static final Pattern STACK_FRAME_PATTERN =
            Pattern.compile("at\\s+([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)+)\\.[a-zA-Z_$][a-zA-Z0-9_$]*\\(");

    private final AiRefactorAgent aiRefactorAgent;
    private final GitWorkspaceService gitWorkspaceService;
    private final int maxFilesPerAttempt;

    public AiRepairPipelineStep(AiRefactorAgent aiRefactorAgent, GitWorkspaceService gitWorkspaceService) {
        this(aiRefactorAgent, gitWorkspaceService, DEFAULT_MAX_FILES_PER_ATTEMPT);
    }

    public AiRepairPipelineStep(
            AiRefactorAgent aiRefactorAgent,
            GitWorkspaceService gitWorkspaceService,
            int maxFilesPerAttempt
    ) {
        this.aiRefactorAgent = Objects.requireNonNull(aiRefactorAgent, "aiRefactorAgent must not be null");
        this.gitWorkspaceService = Objects.requireNonNull(gitWorkspaceService, "gitWorkspaceService must not be null");
        if (maxFilesPerAttempt <= 0) {
            throw new IllegalArgumentException("maxFilesPerAttempt must be > 0");
        }
        this.maxFilesPerAttempt = maxFilesPerAttempt;
    }

    @Override
    public void repair(Path repoPath, MigrationPlan plan, TestRunResult failingResult, int attempt) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(failingResult, "failingResult must not be null");

        Path normalizedRoot = repoPath.toAbsolutePath().normalize();
        boolean appliedAny = false;

        List<String> injectedDeps = PomDependencyInjector.injectMissingDependencies(normalizedRoot, failingResult);
        if (!injectedDeps.isEmpty()) {
            log.info("Injected missing Maven dependencies into pom.xml on attempt {}: {}", attempt, injectedDeps);
            appliedAny = true;
        }

        List<String> targetFiles = selectTargetFiles(normalizedRoot, plan, failingResult);
        for (String relativeFile : targetFiles) {
            String guidance = guidanceForFile(normalizedRoot, plan, relativeFile);
            try {
                aiRefactorAgent.repairFile(normalizedRoot, relativeFile, failingResult, guidance);
                appliedAny = true;
            } catch (IllegalStateException | IllegalArgumentException ex) {
                // Skip invalid model patches (e.g., repeated blank CodePatch) so the orchestrator
                // can continue remaining files or escalate cleanly to NEEDS_HUMAN_REVIEW with a report.
                log.warn("Skipping AI repair attempt {} for {}: {}", attempt, relativeFile, ex.getMessage());
            }
        }

        if (appliedAny && Files.isDirectory(normalizedRoot.resolve(".git"))) {
            gitWorkspaceService.commitPhase(normalizedRoot, "refactor(ai): repair attempt " + attempt);
        }
    }

    List<String> selectTargetFiles(Path repoRoot, MigrationPlan plan, TestRunResult failingResult) {
        Set<String> selected = new LinkedHashSet<>();

        for (CompilerError error : failingResult.compilerErrors()) {
            resolveRepoRelativeFile(repoRoot, plan, error.filePath()).ifPresent(selected::add);
            if (selected.size() >= maxFilesPerAttempt) {
                return List.copyOf(selected);
            }
        }

        if (selected.isEmpty()) {
            // Prefer production classes explicitly implicated by a test failure stack trace
            // (e.g., Spring SecurityConfig bean instantiation error) before blaming the test class.
            for (TestFailure failure : failingResult.testFailures()) {
                for (String sourceFile : resolveProductionFilesFromFailure(repoRoot, failure)) {
                    selected.add(sourceFile);
                    if (selected.size() >= maxFilesPerAttempt) {
                        return List.copyOf(selected);
                    }
                }
            }
        }

        if (selected.isEmpty()) {
            for (TestFailure failure : failingResult.testFailures()) {
                resolveTestClassFile(repoRoot, failure.testClass()).ifPresent(selected::add);
                if (selected.size() >= maxFilesPerAttempt) {
                    return List.copyOf(selected);
                }
            }
        }

        if (selected.isEmpty()) {
            for (MigrationStep step : plan.orderedSteps()) {
                if (step.strategy() == StepStrategy.AI_SEMANTIC_REFACTOR) {
                    for (String target : step.targetFiles()) {
                        resolveRepoRelativeFile(repoRoot, plan, target).ifPresent(selected::add);
                        if (selected.size() >= maxFilesPerAttempt) {
                            return List.copyOf(selected);
                        }
                    }
                }
            }
        }

        return List.copyOf(selected);
    }

    private static Optional<String> resolveRepoRelativeFile(Path repoRoot, MigrationPlan plan, String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return Optional.empty();
        }
        String candidate = rawPath.replace('\\', '/').trim();
        if (candidate.startsWith("/workspace/")) {
            candidate = candidate.substring("/workspace/".length());
        } else if (candidate.length() >= 4
                && candidate.charAt(0) == '/'
                && Character.isLetter(candidate.charAt(1))
                && candidate.charAt(2) == ':'
                && candidate.charAt(3) == '/') {
            // Normalize URI-style Windows paths such as "/C:/repo/src/..."
            candidate = candidate.substring(1);
        }
        if (candidate.isBlank()) {
            return Optional.empty();
        }

        Path candidatePath = tryParsePath(candidate);
        if (candidatePath == null) {
            return Optional.empty();
        }
        if (candidate.startsWith("/") || candidatePath.isAbsolute()) {
            Path asPath = candidatePath.normalize();
            if (asPath.startsWith(repoRoot)) {
                candidate = repoRoot.relativize(asPath).toString().replace('\\', '/');
            } else {
                Path fileNamePath = asPath.getFileName();
                if (fileNamePath == null) {
                    return Optional.empty();
                }
                candidate = fileNamePath.toString();
            }
        }

        Path direct = tryResolveInsideRepo(repoRoot, candidate);
        if (direct != null && Files.isRegularFile(direct)) {
            return Optional.of(repoRoot.relativize(direct).toString().replace('\\', '/'));
        }

        Path parsedForName = tryParsePath(candidate);
        Path fileNamePath = parsedForName == null ? null : parsedForName.getFileName();
        if (fileNamePath == null) {
            return Optional.empty();
        }
        String fileName = fileNamePath.toString();
        if (fileName.isBlank()) {
            return Optional.empty();
        }
        for (MigrationStep step : plan.orderedSteps()) {
            for (String plannedFile : step.targetFiles()) {
                String normalizedPlanned = plannedFile.replace('\\', '/');
                if (normalizedPlanned.equals(candidate)
                        || normalizedPlanned.endsWith("/" + fileName)) {
                    Path plannedPath = tryResolveInsideRepo(repoRoot, normalizedPlanned);
                    if (plannedPath != null && Files.isRegularFile(plannedPath)) {
                        return Optional.of(normalizedPlanned);
                    }
                }
            }
        }

        return findSingleFileByName(repoRoot.resolve("src"), repoRoot, fileName);
    }

    private static Path tryParsePath(String raw) {
        try {
            return Path.of(raw);
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    private static Path tryResolveInsideRepo(Path repoRoot, String relativeOrCandidate) {
        try {
            Path resolved = repoRoot.resolve(relativeOrCandidate).normalize();
            return resolved.startsWith(repoRoot) ? resolved : null;
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    private static List<String> resolveProductionFilesFromFailure(Path repoRoot, TestFailure failure) {
        if (failure == null) {
            return List.of();
        }
        String combined = (failure.message() == null ? "" : failure.message())
                + "\n"
                + (failure.stackTrace() == null ? "" : failure.stackTrace());
        if (combined.isBlank()) {
            return List.of();
        }
        Set<String> matches = new LinkedHashSet<>();

        Matcher resourceMatcher = CLASS_RESOURCE_PATTERN.matcher(combined);
        while (resourceMatcher.find()) {
            String candidate = stripInnerClass(resourceMatcher.group(1));
            addIfMainJavaExists(repoRoot, candidate, matches);
        }

        Matcher frameMatcher = STACK_FRAME_PATTERN.matcher(combined);
        while (frameMatcher.find()) {
            String candidate = stripInnerClass(frameMatcher.group(1)).replace('.', '/');
            addIfMainJavaExists(repoRoot, candidate, matches);
        }

        return List.copyOf(matches);
    }

    private static String stripInnerClass(String classPathOrFqn) {
        int dollar = classPathOrFqn.indexOf('$');
        return dollar >= 0 ? classPathOrFqn.substring(0, dollar) : classPathOrFqn;
    }

    private static void addIfMainJavaExists(Path repoRoot, String slashClassPath, Set<String> target) {
        String relative = "src/main/java/" + slashClassPath + ".java";
        Path resolved = tryResolveInsideRepo(repoRoot, relative);
        if (resolved != null && Files.isRegularFile(resolved)) {
            target.add(relative);
        }
    }

    private static Optional<String> resolveTestClassFile(Path repoRoot, String testClass) {
        if (testClass == null || testClass.isBlank()) {
            return Optional.empty();
        }
        String trimmed = testClass.trim();
        String expectedPath = "src/test/java/" + trimmed.replace('.', '/') + ".java";
        if (Files.isRegularFile(repoRoot.resolve(expectedPath))) {
            return Optional.of(expectedPath);
        }
        int lastDot = trimmed.lastIndexOf('.');
        String simpleName = lastDot >= 0 ? trimmed.substring(lastDot + 1) : trimmed;
        return findSingleFileByName(repoRoot.resolve("src/test/java"), repoRoot, simpleName + ".java");
    }

    private static Optional<String> findSingleFileByName(Path searchRoot, Path repoRoot, String fileName) {
        if (!Files.isDirectory(searchRoot)) {
            return Optional.empty();
        }
        try (Stream<Path> walk = Files.walk(searchRoot)) {
            List<String> matches = walk
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(fileName))
                    .map(path -> repoRoot.relativize(path).toString().replace('\\', '/'))
                    .sorted()
                    .limit(2)
                    .toList();
            return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to search for " + fileName + " under " + searchRoot, ex);
        }
    }

    private static final int MAX_BASELINE_DIFF_CHARS = 2500;

    private String guidanceForFile(Path repoRoot, MigrationPlan plan, String relativeFile) {
        List<String> notes = new ArrayList<>();
        for (MigrationStep step : plan.orderedSteps()) {
            for (String target : step.targetFiles()) {
                if (target.replace('\\', '/').equals(relativeFile)) {
                    notes.add(step.title() + ": " + step.targetRecipeOrPrompt());
                }
            }
        }
        String baseGuidance = notes.isEmpty() ? DEFAULT_GUIDANCE : String.join("\n", notes);
        if (!Files.isDirectory(repoRoot.resolve(".git"))) {
            return baseGuidance;
        }
        // Surface prior deterministic-refactor changes so the LLM can restore dropped credentials/annotations.
        String fileDiff = gitWorkspaceService.diffFromBaseline(repoRoot, relativeFile);
        if (fileDiff == null || fileDiff.isBlank()) {
            return baseGuidance;
        }
        String clipped = fileDiff.length() > MAX_BASELINE_DIFF_CHARS
                ? fileDiff.substring(0, MAX_BASELINE_DIFF_CHARS) + "\n... (diff truncated)"
                : fileDiff;
        return baseGuidance + "\n\nPrevious changes to this file since baseline (preserve original behavior/credentials):\n"
                + "```diff\n" + clipped + "\n```";
    }
}
