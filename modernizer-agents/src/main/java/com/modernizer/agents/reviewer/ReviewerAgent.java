package com.modernizer.agents.reviewer;

import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.git.GitWorkspaceService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Guardrail reviewer evaluating candidate migrations before PR creation.
 * <p>
 * Layer 1 (deterministic hard gate) rejects immediately with {@link RiskLevel#HIGH} when
 * compilation/tests failed, test counts dropped, assertions weakened/vanished, tests were
 * removed, or {@code @Disabled}/{@code @Ignore} annotations were added.
 * Layer 2 flags files modified outside {@link MigrationPlan} scope as human-review warnings
 * ({@link RiskLevel#MEDIUM}).
 */
public class ReviewerAgent {

    private final TestIntegrityChecker integrityChecker;
    private final Function<Path, List<String>> changedFilesProvider;
    private final SemanticDiffReviewer semanticDiffReviewer;

    public ReviewerAgent(TestIntegrityChecker integrityChecker, GitWorkspaceService gitWorkspaceService) {
        this(integrityChecker, gitWorkspaceService, null);
    }

    public ReviewerAgent(
            TestIntegrityChecker integrityChecker,
            GitWorkspaceService gitWorkspaceService,
            SemanticDiffReviewer semanticDiffReviewer
    ) {
        this(
                integrityChecker,
                repo -> {
                    Objects.requireNonNull(gitWorkspaceService, "gitWorkspaceService must not be null");
                    return Files.isDirectory(repo.resolve(".git"))
                            ? gitWorkspaceService.changedFilesFromBaseline(repo)
                            : List.of();
                },
                semanticDiffReviewer
        );
    }

    public ReviewerAgent(
            TestIntegrityChecker integrityChecker,
            Function<Path, List<String>> changedFilesProvider
    ) {
        this(integrityChecker, changedFilesProvider, null);
    }

    public ReviewerAgent(
            TestIntegrityChecker integrityChecker,
            Function<Path, List<String>> changedFilesProvider,
            SemanticDiffReviewer semanticDiffReviewer
    ) {
        this.integrityChecker = Objects.requireNonNull(integrityChecker, "integrityChecker must not be null");
        this.changedFilesProvider = Objects.requireNonNull(changedFilesProvider, "changedFilesProvider must not be null");
        this.semanticDiffReviewer = semanticDiffReviewer;
    }

    /**
     * Evaluates deterministic anti-cheating guardrails (Layer 1), plan-scope warnings (Layer 2),
     * and optional LLM semantic diff review (Layer 3) for {@code repoPath}.
     */
    public ReviewDecision review(
            Path repoPath,
            MigrationManifest manifest,
            MigrationPlan plan,
            TestRunResult testResult
    ) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Objects.requireNonNull(manifest, "manifest must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(testResult, "testResult must not be null");

        List<String> blockedReasons = new ArrayList<>();
        if (!testResult.compiled() || !testResult.testsPassed()) {
            blockedReasons.add("Candidate changes did not compile and pass all tests before review.");
        }

        checkTestIntegrity(repoPath, manifest, blockedReasons);

        // Fail fast on hard invariant violations without running further checks or LLM calls.
        if (!blockedReasons.isEmpty()) {
            return new ReviewDecision(false, RiskLevel.HIGH, blockedReasons, List.of());
        }

        List<String> rawChangedFiles = changedFilesProvider.apply(repoPath);
        List<String> changedFiles = rawChangedFiles == null ? List.of() : rawChangedFiles;

        List<String> warnings = new ArrayList<>(checkPlanScope(changedFiles, plan));
        RiskLevel riskLevel = warnings.isEmpty() ? RiskLevel.LOW : RiskLevel.MEDIUM;

        if (semanticDiffReviewer != null) {
            SemanticReviewResult semantic = semanticDiffReviewer.review(repoPath, changedFiles);
            if (semantic == null) {
                warnings.add("Semantic warning: Semantic diff review returned no result (manual check required).");
                riskLevel = maxRisk(riskLevel, RiskLevel.MEDIUM);
            } else {
                for (String regression : semantic.blockingRegressions()) {
                    blockedReasons.add("Semantic regression: " + regression);
                }
                for (String warning : semantic.warnings()) {
                    warnings.add("Semantic warning: " + warning);
                }
                riskLevel = maxRisk(riskLevel, semantic.riskLevel());
            }
        }

        if (!blockedReasons.isEmpty()) {
            return new ReviewDecision(false, RiskLevel.HIGH, blockedReasons, warnings);
        }
        return new ReviewDecision(true, riskLevel, List.of(), warnings);
    }

    private void checkTestIntegrity(Path repoPath, MigrationManifest manifest, List<String> blockedReasons) {
        TestIntegrityReport report = integrityChecker.inspect(repoPath, manifest);
        if (report == null) {
            blockedReasons.add("Test integrity check returned no report (fail-closed).");
            return;
        }

        if (report.currentTestCount() < manifest.baselineTestCount()) {
            blockedReasons.add("Test count dropped: " + manifest.baselineTestCount()
                    + " -> " + report.currentTestCount());
        }

        Map<String, Integer> currentAssertions = normalizeAssertionMap(report.currentAssertionsPerTestFile());
        for (Map.Entry<String, Integer> baselineEntry : manifest.assertionsPerTestFile().entrySet()) {
            String normalizedFile = normalizePath(baselineEntry.getKey());
            int baselineCount = baselineEntry.getValue() == null ? 0 : baselineEntry.getValue();
            Integer currentCount = currentAssertions.get(normalizedFile);

            if (currentCount == null) {
                if (baselineCount > 0) {
                    blockedReasons.add("Baseline test file missing or unscanned: " + normalizedFile
                            + " (" + baselineCount + " -> 0 assertions)");
                }
            } else if (currentCount < baselineCount) {
                blockedReasons.add("Assertion count dropped in " + normalizedFile + ": "
                        + baselineCount + " -> " + currentCount);
            }
        }

        for (String removedMethod : report.removedTestMethods()) {
            blockedReasons.add("Removed test method: " + removedMethod);
        }
        for (String disabledAnnotation : report.addedDisabledAnnotations()) {
            blockedReasons.add("Disabled/ignored test added: " + disabledAnnotation);
        }
        blockedReasons.addAll(report.additionalViolations());
    }

    private List<String> checkPlanScope(List<String> changedFiles, MigrationPlan plan) {
        if (changedFiles.isEmpty()) {
            return List.of();
        }

        Set<String> plannedFiles = new LinkedHashSet<>();
        for (MigrationStep step : plan.orderedSteps()) {
            for (String targetFile : step.targetFiles()) {
                if (targetFile != null && !targetFile.isBlank()) {
                    plannedFiles.add(normalizePath(targetFile));
                }
            }
        }

        Set<String> unexpectedFiles = new TreeSet<>();
        for (String changedFile : changedFiles) {
            if (changedFile == null || changedFile.isBlank()) {
                continue;
            }
            String normalizedChanged = normalizePath(changedFile);
            if (!plannedFiles.contains(normalizedChanged)) {
                unexpectedFiles.add(normalizedChanged);
            }
        }

        List<String> warnings = new ArrayList<>();
        for (String unexpected : unexpectedFiles) {
            warnings.add("Modified outside MigrationPlan scope: " + unexpected);
        }
        return warnings;
    }

    private static RiskLevel maxRisk(RiskLevel first, RiskLevel second) {
        return first.ordinal() >= second.ordinal() ? first : second;
    }

    private static Map<String, Integer> normalizeAssertionMap(Map<String, Integer> assertionsByFile) {
        Map<String, Integer> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : assertionsByFile.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                continue;
            }
            String key = normalizePath(entry.getKey());
            int count = entry.getValue() == null ? 0 : entry.getValue();
            // Fail conservative if two path variants map to the same normalized file.
            normalized.merge(key, count, Math::min);
        }
        return normalized;
    }

    static String normalizePath(String rawPath) {
        String normalized = rawPath.trim().replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        return normalized;
    }
}
