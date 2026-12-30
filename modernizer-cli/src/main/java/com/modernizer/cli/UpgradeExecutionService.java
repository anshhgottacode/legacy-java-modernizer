package com.modernizer.cli;

import com.modernizer.agents.orchestrator.AgentsDefaultConfig;
import com.modernizer.agents.orchestrator.AiRepairPipelineStep;
import com.modernizer.agents.orchestrator.DeterministicDependencyTestRunner;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService.CheckpointStep;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService.PipelineHooks;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService.RepairStep;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService.ReviewStep;
import com.modernizer.agents.orchestrator.MigrationOrchestratorService.RollbackStep;
import com.modernizer.agents.orchestrator.MigrationRunReport;
import com.modernizer.agents.orchestrator.OrchestratorState;
import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.agents.reviewer.AstIntegrityCheckerAdapter;
import com.modernizer.agents.reviewer.ReviewerAgent;
import com.modernizer.agents.reviewer.SemanticDiffReviewer;
import com.modernizer.cli.UpgradeCommand.ExecutionMode;
import com.modernizer.cli.UpgradeCommand.UpgradeRequest;
import com.modernizer.cli.report.HtmlReportGenerator;
import com.modernizer.cli.report.MetricsCollector;
import com.modernizer.cli.report.MigrationMetrics;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.metrics.LlmUsageTracker.LlmUsageSnapshot;
import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitHubPrService;
import com.modernizer.git.GitHubPrService.CreatedPullRequest;
import com.modernizer.git.GitHubPrService.GitHubRepo;
import com.modernizer.git.GitHubPrService.PullRequestSummary;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import com.modernizer.scanner.AstIntegrityChecker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import picocli.CommandLine;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates workspace isolation, pre-existing {@code @Disabled} baselining, orchestrator
 * execution with the CLI {@code --max-retries} budget, and optional branch push + GitHub PR creation.
 */
@Service
public class UpgradeExecutionService {

    static final int LLM_ONLY_MAX_FILE_CHARS = 8_000;
    private static final String DEFAULT_PR_TITLE = "chore: modernize to Java 21 / Spring Boot 3.x";
    private static final Path DEFAULT_REPORT_PATH = Path.of("migration-report.html");

    private final CodeScanner codeScanner;
    private final TestRunner testRunner;
    private final Function<MigrationManifest, MigrationPlan> planner;
    private final GitWorkspaceService gitWorkspaceService;
    private final GitHubPrService gitHubPrService;
    private final AstIntegrityChecker astIntegrityChecker;
    private final OpenRewriteRunner openRewriteRunner;
    private final AiRefactorAgent aiRefactorAgent;
    private final AiRepairPipelineStep aiRepairStep;
    private final SemanticDiffReviewer semanticDiffReviewer;
    private final LlmUsageTracker usageTracker;
    private final MetricsCollector metricsCollector;
    private final HtmlReportGenerator reportGenerator;
    private final Path reportOutputPath;
    private final Supplier<String> githubTokenSupplier;
    private final PrintStream out;
    private final PrintStream err;

    @Autowired
    public UpgradeExecutionService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            MigrationPlannerAgent plannerAgent,
            GitWorkspaceService gitWorkspaceService,
            GitHubPrService gitHubPrService,
            ObjectProvider<OpenRewriteRunner> openRewriteRunnerProvider,
            ObjectProvider<AiRefactorAgent> aiRefactorAgentProvider,
            ObjectProvider<AiRepairPipelineStep> aiRepairStepProvider,
            ObjectProvider<SemanticDiffReviewer> semanticDiffReviewerProvider,
            ObjectProvider<LlmUsageTracker> usageTrackerProvider
    ) {
        this(
                codeScanner,
                testRunner,
                Objects.requireNonNull(plannerAgent, "plannerAgent must not be null")::plan,
                gitWorkspaceService,
                gitHubPrService,
                new AstIntegrityChecker(),
                openRewriteRunnerProvider.getIfAvailable(),
                aiRefactorAgentProvider.getIfAvailable(),
                aiRepairStepProvider.getIfAvailable(),
                semanticDiffReviewerProvider.getIfAvailable(),
                usageTrackerProvider.getIfAvailable(),
                new MetricsCollector(),
                new HtmlReportGenerator(),
                DEFAULT_REPORT_PATH,
                () -> System.getenv("GITHUB_TOKEN"),
                System.out,
                System.err
        );
    }

    UpgradeExecutionService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            Function<MigrationManifest, MigrationPlan> planner,
            GitWorkspaceService gitWorkspaceService,
            GitHubPrService gitHubPrService,
            AstIntegrityChecker astIntegrityChecker,
            OpenRewriteRunner openRewriteRunner,
            AiRepairPipelineStep aiRepairStep,
            SemanticDiffReviewer semanticDiffReviewer,
            Supplier<String> githubTokenSupplier,
            PrintStream out,
            PrintStream err
    ) {
        this(
                codeScanner,
                testRunner,
                planner,
                gitWorkspaceService,
                gitHubPrService,
                astIntegrityChecker,
                openRewriteRunner,
                null,
                aiRepairStep,
                semanticDiffReviewer,
                null,
                new MetricsCollector(),
                new HtmlReportGenerator(),
                null,
                githubTokenSupplier,
                out,
                err
        );
    }

    UpgradeExecutionService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            Function<MigrationManifest, MigrationPlan> planner,
            GitWorkspaceService gitWorkspaceService,
            GitHubPrService gitHubPrService,
            AstIntegrityChecker astIntegrityChecker,
            OpenRewriteRunner openRewriteRunner,
            AiRepairPipelineStep aiRepairStep,
            SemanticDiffReviewer semanticDiffReviewer,
            LlmUsageTracker usageTracker,
            MetricsCollector metricsCollector,
            HtmlReportGenerator reportGenerator,
            Path reportOutputPath,
            Supplier<String> githubTokenSupplier,
            PrintStream out,
            PrintStream err
    ) {
        this(
                codeScanner,
                testRunner,
                planner,
                gitWorkspaceService,
                gitHubPrService,
                astIntegrityChecker,
                openRewriteRunner,
                null,
                aiRepairStep,
                semanticDiffReviewer,
                usageTracker,
                metricsCollector,
                reportGenerator,
                reportOutputPath,
                githubTokenSupplier,
                out,
                err
        );
    }

    UpgradeExecutionService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            Function<MigrationManifest, MigrationPlan> planner,
            GitWorkspaceService gitWorkspaceService,
            GitHubPrService gitHubPrService,
            AstIntegrityChecker astIntegrityChecker,
            OpenRewriteRunner openRewriteRunner,
            AiRefactorAgent aiRefactorAgent,
            AiRepairPipelineStep aiRepairStep,
            SemanticDiffReviewer semanticDiffReviewer,
            LlmUsageTracker usageTracker,
            MetricsCollector metricsCollector,
            HtmlReportGenerator reportGenerator,
            Path reportOutputPath,
            Supplier<String> githubTokenSupplier,
            PrintStream out,
            PrintStream err
    ) {
        this.codeScanner = Objects.requireNonNull(codeScanner, "codeScanner must not be null");
        this.testRunner = Objects.requireNonNull(testRunner, "testRunner must not be null");
        this.planner = Objects.requireNonNull(planner, "planner must not be null");
        this.gitWorkspaceService = Objects.requireNonNull(gitWorkspaceService, "gitWorkspaceService must not be null");
        this.gitHubPrService = Objects.requireNonNull(gitHubPrService, "gitHubPrService must not be null");
        this.astIntegrityChecker = Objects.requireNonNull(astIntegrityChecker, "astIntegrityChecker must not be null");
        this.openRewriteRunner = openRewriteRunner;
        this.aiRefactorAgent = aiRefactorAgent;
        this.aiRepairStep = aiRepairStep;
        this.semanticDiffReviewer = semanticDiffReviewer;
        this.usageTracker = usageTracker;
        this.metricsCollector = Objects.requireNonNull(metricsCollector, "metricsCollector must not be null");
        this.reportGenerator = Objects.requireNonNull(reportGenerator, "reportGenerator must not be null");
        this.reportOutputPath = reportOutputPath;
        this.githubTokenSupplier = Objects.requireNonNull(githubTokenSupplier, "githubTokenSupplier must not be null");
        this.out = Objects.requireNonNull(out, "out must not be null");
        this.err = Objects.requireNonNull(err, "err must not be null");
    }

    /**
     * Executes an {@link UpgradeRequest} and returns a Picocli-compatible exit code.
     */
    public int execute(UpgradeRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        String githubToken = null;
        GitHubRepo targetRepo = null;
        if (request.openPr()) {
            githubToken = githubTokenSupplier.get();
            if (githubToken == null || githubToken.isBlank()) {
                err.println("ERROR: GITHUB_TOKEN environment variable must be set when --open-pr is enabled.");
                return CommandLine.ExitCode.SOFTWARE;
            }
            if (isRemoteUrl(request.repo())) {
                try {
                    targetRepo = GitHubPrService.parseRepository(request.repo());
                } catch (IllegalArgumentException ex) {
                    err.println("ERROR: " + ex.getMessage());
                    return CommandLine.ExitCode.SOFTWARE;
                }
            }
        }

        Path workspace;
        try {
            workspace = prepareWorkspace(request.repo());
        } catch (RuntimeException ex) {
            err.println("ERROR: Failed to prepare workspace for " + request.repo() + ": " + ex.getMessage());
            return CommandLine.ExitCode.SOFTWARE;
        }

        if (request.openPr() && targetRepo == null) {
            try {
                String originUrl = gitWorkspaceService.remoteUrl(workspace, "origin")
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Local repository has no 'origin' remote; cannot open a GitHub pull request."
                        ));
                targetRepo = GitHubPrService.parseRepository(originUrl);
            } catch (RuntimeException ex) {
                err.println("ERROR: " + ex.getMessage());
                return CommandLine.ExitCode.SOFTWARE;
            }
        }

        // Snapshot pre-existing @Disabled/@Ignore counts so repos like spring-petclinic
        // do not trigger false-positive TEST_DISABLED blocks post-migration.
        ExecutionMode mode = request.mode();
        Map<String, Integer> baselineDisabled = astIntegrityChecker.countDisabledPerFile(workspace);
        SemanticDiffReviewer activeSemanticReviewer = mode == ExecutionMode.OPENREWRITE_ONLY
                ? null
                : semanticDiffReviewer;
        ReviewerAgent reviewerAgent = new ReviewerAgent(
                new AstIntegrityCheckerAdapter(astIntegrityChecker, baselineDisabled),
                gitWorkspaceService,
                activeSemanticReviewer
        );

        MigrationManifest[] capturedManifest = new MigrationManifest[1];
        Function<MigrationManifest, MigrationPlan> activePlanner = mode == ExecutionMode.OPENREWRITE_ONLY
                ? manifest -> defaultOpenRewritePlan()
                : manifest -> {
                    capturedManifest[0] = manifest;
                    return planner.apply(manifest);
                };
        BiConsumer<Path, MigrationPlan> deterministicRefactor = mode == ExecutionMode.LLM_ONLY
                ? llmOnlyInitialRefactorHook(capturedManifest)
                : AgentsDefaultConfig.deterministicRefactorHook(openRewriteRunner, gitWorkspaceService);
        int effectiveMaxRetries = mode == ExecutionMode.OPENREWRITE_ONLY ? 0 : request.maxRetries();
        RepairStep repairStep = mode == ExecutionMode.OPENREWRITE_ONLY || aiRepairStep == null
                ? (repo, plan, failure, attempt) -> {}
                : aiRepairStep;
        ReviewStep reviewStep = reviewerAgent::review;
        CheckpointStep checkpoint = repo -> Files.isDirectory(repo.resolve(".git"))
                ? Optional.of(gitWorkspaceService.headCommitSha(repo))
                : Optional.empty();
        RollbackStep rollback = (repo, checkpointRef) -> {
            if (Files.isDirectory(repo.resolve(".git"))) {
                gitWorkspaceService.resetToCommit(repo, checkpointRef);
            }
        };

        // PR creation runs after orchestrator completion so PullRequestSummary receives
        // baselineResult, repairAttempts, and rolledBack from the full MigrationRunReport.
        PipelineHooks hooks = new PipelineHooks(
                deterministicRefactor,
                repairStep,
                reviewStep,
                (repo, plan, result, decision) -> "deferred://cli-pr-creator",
                checkpoint,
                rollback
        );

        TestRunner activeTestRunner = mode == ExecutionMode.OPENREWRITE_ONLY
                && Boolean.getBoolean("modernizer.isolated-worker")
                ? new DeterministicDependencyTestRunner(testRunner, repo -> {
                    if (Files.isDirectory(repo.resolve(".git"))) {
                        gitWorkspaceService.commitPhase(repo, "refactor: restore JDK-removed dependencies");
                    }
                }) : testRunner;
        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                codeScanner,
                activeTestRunner,
                activePlanner,
                hooks,
                effectiveMaxRetries
        );

        out.printf("Mode: %s | maxRetries=%d%n", mode.cliValue(), effectiveMaxRetries);
        out.printf("Ports: scanner=%s, testRunner=%s, openRewrite=%s, aiRepair=%s, semanticReviewer=%s%n",
                codeScanner.getClass().getSimpleName(),
                testRunner.getClass().getSimpleName(),
                mode == ExecutionMode.LLM_ONLY || openRewriteRunner == null ? "none" : openRewriteRunner.getClass().getSimpleName(),
                mode == ExecutionMode.OPENREWRITE_ONLY || aiRepairStep == null ? "none" : aiRepairStep.getClass().getSimpleName(),
                activeSemanticReviewer == null ? "none" : activeSemanticReviewer.getClass().getSimpleName());

        if (usageTracker != null) {
            usageTracker.reset();
        }
        MigrationRunReport report = orchestrator.run(workspace);
        printSummary(workspace, report);

        if (report.finalState() != OrchestratorState.COMPLETED) {
            writeHtmlReport(request.repo(), workspace, report, null);
            return CommandLine.ExitCode.SOFTWARE;
        }

        if (!request.openPr()) {
            writeHtmlReport(request.repo(), workspace, report, null);
            out.println("Dry-run complete (--open-pr not specified). Workspace: " + workspace);
            return CommandLine.ExitCode.OK;
        }

        String prUrl = null;
        try {
            String headBranch = gitWorkspaceService.currentBranch(workspace);
            String baseBranch = gitWorkspaceService.baselineBranch(workspace);
            gitWorkspaceService.pushBranch(workspace, headBranch, githubToken);

            PullRequestSummary summary = new PullRequestSummary(
                    DEFAULT_PR_TITLE,
                    baseBranch,
                    headBranch,
                    report.plan(),
                    report.baselineResult(),
                    report.finalTestResult(),
                    report.repairAttempts(),
                    report.reviewDecision(),
                    report.rolledBack()
            );
            CreatedPullRequest pr = gitHubPrService.createPullRequest(targetRepo, summary, githubToken);
            prUrl = pr.htmlUrl();
            out.printf("Opened pull request #%d: %s%n", pr.number(), prUrl);
            return CommandLine.ExitCode.OK;
        } catch (RuntimeException ex) {
            err.println("ERROR: Failed to push branch or open pull request: " + ex.getMessage());
            return CommandLine.ExitCode.SOFTWARE;
        } finally {
            writeHtmlReport(request.repo(), workspace, report, prUrl);
        }
    }

    private BiConsumer<Path, MigrationPlan> llmOnlyInitialRefactorHook(MigrationManifest[] capturedManifest) {
        return (repo, plan) -> {
            if (aiRefactorAgent == null || capturedManifest[0] == null) {
                return;
            }
            Map<String, List<String>> issuesByFile = new LinkedHashMap<>();
            for (CodeIssue issue : capturedManifest[0].issues()) {
                if (issue.filePath() == null || issue.filePath().isBlank()) {
                    continue;
                }
                String normalized = issue.filePath().replace('\\', '/');
                issuesByFile.computeIfAbsent(normalized, k -> new ArrayList<>())
                        .add("[" + issue.category() + "] " + issue.description());
            }
            // Ensure pom.xml is migrated first so the repo targets Java 21 / Spring Boot 3.4 before JDK 21 tests run.
            List<String> orderedFiles = new ArrayList<>();
            if (issuesByFile.containsKey("pom.xml")) {
                orderedFiles.add("pom.xml");
            }
            for (String file : issuesByFile.keySet()) {
                if (!"pom.xml".equals(file)) {
                    orderedFiles.add(file);
                }
            }
            TestRunResult emptyResult = new TestRunResult(false, false, 0, 0, 0L, List.of(), List.of());
            for (String relativeFile : orderedFiles) {
                Path targetPath = repo.resolve(relativeFile).normalize();
                if (targetPath.startsWith(repo.toAbsolutePath().normalize()) && Files.isRegularFile(targetPath)) {
                    try {
                        long charCount = Files.readString(targetPath).length();
                        if (charCount > LLM_ONLY_MAX_FILE_CHARS) {
                            err.printf(
                                    "  [llm-only] WARNING: skipping %s (%d chars exceeds %d-char local context guard; "
                                            + "use --mode hybrid or raise Ollama num-ctx)%n",
                                    relativeFile, charCount, LLM_ONLY_MAX_FILE_CHARS
                            );
                            continue;
                        }
                    } catch (java.io.IOException ignored) {
                        // Fall through to repairFile so its existing error reporting handles unreadable files.
                    }
                }
                String guidance = "Migrate this file directly from Java 8 / Spring Boot 2.x to Java 21 / Spring Boot 3.4 "
                        + "(without OpenRewrite). Detected issues:\n- "
                        + String.join("\n- ", issuesByFile.get(relativeFile));
                try {
                    aiRefactorAgent.repairFile(repo, relativeFile, emptyResult, guidance);
                    out.println("  [llm-only] patched " + relativeFile);
                } catch (RuntimeException ex) {
                    err.println("  [llm-only] WARNING: failed to patch " + relativeFile + ": " + ex.getMessage());
                }
            }
            if (Files.isDirectory(repo.resolve(".git"))) {
                gitWorkspaceService.commitPhase(repo, "refactor(llm-only): initial LLM migration");
            }
        };
    }

    private static MigrationPlan defaultOpenRewritePlan() {
        return new MigrationPlan(List.of(
                new MigrationStep(
                        1,
                        "Upgrade project to Java 21",
                        StepStrategy.OPENREWRITE_RECIPE,
                        OpenRewriteRunner.RECIPE_UPGRADE_TO_JAVA_21,
                        List.of("pom.xml")
                ),
                new MigrationStep(
                        2,
                        "Upgrade Spring Boot to 3.4",
                        StepStrategy.OPENREWRITE_RECIPE,
                        OpenRewriteRunner.RECIPE_UPGRADE_SPRING_BOOT_3_4,
                        List.of("pom.xml")
                )
        ));
    }

    private void writeHtmlReport(String repoTarget, Path workspace, MigrationRunReport report, String prUrl) {
        if (reportOutputPath == null) {
            return;
        }
        try {
            LlmUsageSnapshot usage = usageTracker == null ? LlmUsageSnapshot.empty() : usageTracker.snapshot();
            MigrationMetrics metrics = metricsCollector.collect(repoTarget, workspace, report, usage, prUrl);
            Path written = reportGenerator.writeReport(metrics, reportOutputPath);
            out.println("Report: " + written);
        } catch (RuntimeException ex) {
            err.println("WARNING: Failed to write HTML migration report: " + ex.getMessage());
        }
    }

    private Path prepareWorkspace(String repo) {
        if (isRemoteUrl(repo)) {
            return gitWorkspaceService.cloneToTempWorkspace(repo);
        }
        return gitWorkspaceService.prepareWorkspace(Path.of(repo));
    }

    private static boolean isRemoteUrl(String repo) {
        return repo.startsWith("https://")
                || repo.startsWith("http://")
                || repo.startsWith("git@")
                || repo.startsWith("ssh://")
                || repo.startsWith("file://");
    }

    private void printSummary(Path workspace, MigrationRunReport report) {
        out.printf("Migration state: %s | workspace=%s%n", report.finalState(), workspace);
        out.printf("Tests: %s -> %s | repairAttempts=%d | rolledBack=%s%n",
                formatTestSummary(report.baselineResult()),
                formatTestSummary(report.finalTestResult()),
                report.repairAttempts(),
                report.rolledBack());

        ReviewDecision decision = report.reviewDecision();
        if (decision != null) {
            out.printf("Review: approved=%s, risk=%s%n", decision.approved(), decision.riskLevel());
            decision.blockedReasons().forEach(reason -> err.println("  BLOCKED: " + reason));
            decision.humanReviewWarnings().forEach(warning -> out.println("  WARNING: " + warning));
        }
    }

    private static String formatTestSummary(TestRunResult result) {
        if (result == null) {
            return "N/A";
        }
        if (!result.compiled()) {
            return "COMPILE_FAIL(" + result.compilerErrors().size() + " errors)";
        }
        int passed = Math.max(0, result.totalTests() - result.failedTests());
        return passed + "/" + result.totalTests();
    }
}
