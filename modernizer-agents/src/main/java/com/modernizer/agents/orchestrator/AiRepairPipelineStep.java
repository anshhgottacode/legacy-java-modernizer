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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * {@link RepairStep} adapter connecting {@link MigrationOrchestratorService} to
 * {@link AiRefactorAgent} and {@link GitWorkspaceService}.
 */
public class AiRepairPipelineStep implements RepairStep {

    public static final int DEFAULT_MAX_FILES_PER_ATTEMPT = 3;
    private static final String DEFAULT_GUIDANCE = "Fix Java 21 / Spring Boot 3.4 compilation and test failures.";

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
        List<String> targetFiles = selectTargetFiles(normalizedRoot, plan, failingResult);
        if (targetFiles.isEmpty()) {
            return;
        }

        for (String relativeFile : targetFiles) {
            String guidance = guidanceForFile(plan, relativeFile);
            aiRefactorAgent.repairFile(normalizedRoot, relativeFile, failingResult, guidance);
        }

        if (Files.isDirectory(normalizedRoot.resolve(".git"))) {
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
        } else if (candidate.startsWith("/")) {
            Path asPath = Path.of(candidate).normalize();
            if (asPath.startsWith(repoRoot)) {
                candidate = repoRoot.relativize(asPath).toString().replace('\\', '/');
            }
        } else if (Path.of(candidate).isAbsolute()) {
            Path asPath = Path.of(candidate).normalize();
            if (asPath.startsWith(repoRoot)) {
                candidate = repoRoot.relativize(asPath).toString().replace('\\', '/');
            } else {
                candidate = asPath.getFileName().toString();
            }
        }

        Path direct = repoRoot.resolve(candidate).normalize();
        if (direct.startsWith(repoRoot) && Files.isRegularFile(direct)) {
            return Optional.of(repoRoot.relativize(direct).toString().replace('\\', '/'));
        }

        String fileName = Path.of(candidate).getFileName().toString();
        for (MigrationStep step : plan.orderedSteps()) {
            for (String plannedFile : step.targetFiles()) {
                String normalizedPlanned = plannedFile.replace('\\', '/');
                if (normalizedPlanned.equals(candidate)
                        || normalizedPlanned.endsWith("/" + fileName)) {
                    Path plannedPath = repoRoot.resolve(normalizedPlanned).normalize();
                    if (plannedPath.startsWith(repoRoot) && Files.isRegularFile(plannedPath)) {
                        return Optional.of(normalizedPlanned);
                    }
                }
            }
        }

        return findSingleFileByName(repoRoot.resolve("src"), repoRoot, fileName);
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

    private static String guidanceForFile(MigrationPlan plan, String relativeFile) {
        List<String> notes = new ArrayList<>();
        for (MigrationStep step : plan.orderedSteps()) {
            for (String target : step.targetFiles()) {
                if (target.replace('\\', '/').equals(relativeFile)) {
                    notes.add(step.title() + ": " + step.targetRecipeOrPrompt());
                }
            }
        }
        return notes.isEmpty() ? DEFAULT_GUIDANCE : String.join("\n", notes);
    }
}
