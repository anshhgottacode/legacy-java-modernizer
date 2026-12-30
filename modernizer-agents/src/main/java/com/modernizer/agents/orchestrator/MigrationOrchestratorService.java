package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Core orchestration state machine driving a repository through:
 * {@code SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP -> REVIEW -> PR}.
 */
@Service
public class MigrationOrchestratorService {

    public static final int DEFAULT_MAX_REPAIR_RETRIES = 3;
    public static final int DEFAULT_MAX_CONSECUTIVE_REGRESSIONS = 2;
    private static final Logger log = LoggerFactory.getLogger(MigrationOrchestratorService.class);
    private static final int BASELINE_JAVA_VERSION = 8;
    private static final int TARGET_JAVA_VERSION = 21;

    private final CodeScanner codeScanner;
    private final TestRunner testRunner;
    private final Function<MigrationManifest, MigrationPlan> planner;
    private final PipelineHooks hooks;
    private final int maxRepairRetries;

    public MigrationOrchestratorService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            MigrationPlannerAgent plannerAgent
    ) {
        this(
                codeScanner,
                testRunner,
                Objects.requireNonNull(plannerAgent, "plannerAgent must not be null")::plan,
                PipelineHooks.noop(),
                DEFAULT_MAX_REPAIR_RETRIES
        );
    }

    @Autowired
    public MigrationOrchestratorService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            MigrationPlannerAgent plannerAgent,
            ObjectProvider<PipelineHooks> pipelineHooksProvider
    ) {
        this(
                codeScanner,
                testRunner,
                Objects.requireNonNull(plannerAgent, "plannerAgent must not be null")::plan,
                Objects.requireNonNull(pipelineHooksProvider, "pipelineHooksProvider must not be null")
                        .getIfAvailable(PipelineHooks::noop),
                DEFAULT_MAX_REPAIR_RETRIES
        );
    }

    public MigrationOrchestratorService(
            CodeScanner codeScanner,
            TestRunner testRunner,
            Function<MigrationManifest, MigrationPlan> planner,
            PipelineHooks hooks,
            int maxRepairRetries
    ) {
        this.codeScanner = Objects.requireNonNull(codeScanner, "codeScanner must not be null");
        this.testRunner = Objects.requireNonNull(testRunner, "testRunner must not be null");
        this.planner = Objects.requireNonNull(planner, "planner must not be null");
        this.hooks = Objects.requireNonNull(hooks, "hooks must not be null");
        if (maxRepairRetries < 0) {
            throw new IllegalArgumentException("maxRepairRetries must be >= 0");
        }
        this.maxRepairRetries = maxRepairRetries;
    }

    /**
     * Executes the modernization state machine on {@code repoPath}.
     */
    public MigrationRunReport run(Path repoPath) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        List<OrchestratorState> history = new ArrayList<>();

        history.add(OrchestratorState.SCAN);
        log.info("Stage SCAN started for {}", repoPath);
        MigrationManifest manifest = codeScanner.scan(repoPath);

        history.add(OrchestratorState.BASELINE_TEST);
        log.info("Stage BASELINE_TEST (JDK {}) started ({} issues detected)", BASELINE_JAVA_VERSION, manifest.issues().size());
        TestRunResult baselineResult = testRunner.runTests(repoPath, BASELINE_JAVA_VERSION);

        history.add(OrchestratorState.PLAN);
        log.info("Stage PLAN started");
        MigrationPlan plan = planner.apply(manifest);

        history.add(OrchestratorState.DETERMINISTIC_REFACTOR);
        log.info("Stage DETERMINISTIC_REFACTOR started ({} plan steps)", plan.orderedSteps().size());
        hooks.deterministicRefactor().accept(repoPath, plan);

        history.add(OrchestratorState.TEST_LOOP);
        log.info("Stage TEST_LOOP started");
        List<RepairIterationMetric> repairHistory = new ArrayList<>();
        TestRunResult currentResult = testRunner.runTests(repoPath, TARGET_JAVA_VERSION);
        RepairIterationMetric initialMetric = RepairIterationMetric.from(0, currentResult, false);
        repairHistory.add(initialMetric);
        log.info("Stage TEST_LOOP attempt 0: compiled={}, errors={}, failedTests={}",
                initialMetric.compiled(), initialMetric.compilerErrorCount(), initialMetric.failedTestCount());

        int repairAttempts = 0;
        int consecutiveRegressions = 0;
        boolean rolledBack = false;
        String lastStableCheckpoint = hooks.checkpoint().capture(repoPath).orElse(null);

        while (!isPassing(currentResult) && repairAttempts < maxRepairRetries) {
            TestRunResult previousResult = currentResult;
            repairAttempts++;
            log.info("Stage TEST_LOOP running AI repair attempt {}/{}", repairAttempts, maxRepairRetries);
            hooks.aiRepair().repair(repoPath, plan, currentResult, repairAttempts);
            currentResult = testRunner.runTests(repoPath, TARGET_JAVA_VERSION);

            boolean regressed = isRegression(previousResult, currentResult);
            RepairIterationMetric metric = RepairIterationMetric.from(repairAttempts, currentResult, regressed);
            repairHistory.add(metric);
            log.info("Stage TEST_LOOP attempt {} result: compiled={}, errors={}, failedTests={}, regressed={}",
                    repairAttempts, metric.compiled(), metric.compilerErrorCount(), metric.failedTestCount(), regressed);

            if (regressed) {
                consecutiveRegressions++;
                if (consecutiveRegressions >= DEFAULT_MAX_CONSECUTIVE_REGRESSIONS) {
                    if (lastStableCheckpoint != null) {
                        log.warn("Rolling back to checkpoint {} after {} consecutive regressions",
                                lastStableCheckpoint, consecutiveRegressions);
                        hooks.rollback().rollback(repoPath, lastStableCheckpoint);
                        rolledBack = true;
                    }
                    break;
                }
            } else {
                consecutiveRegressions = 0;
                lastStableCheckpoint = hooks.checkpoint().capture(repoPath).orElse(lastStableCheckpoint);
            }
        }

        if (!isPassing(currentResult)) {
            history.add(OrchestratorState.NEEDS_HUMAN_REVIEW);
            return new MigrationRunReport(
                    OrchestratorState.NEEDS_HUMAN_REVIEW,
                    history,
                    manifest,
                    baselineResult,
                    plan,
                    currentResult,
                    repairAttempts,
                    null,
                    null,
                    repairHistory,
                    rolledBack
            );
        }

        history.add(OrchestratorState.REVIEW);
        log.info("Stage REVIEW started");
        ReviewDecision decision = hooks.reviewer().review(repoPath, manifest, plan, currentResult);
        if (decision == null || !decision.approved()) {
            history.add(OrchestratorState.NEEDS_HUMAN_REVIEW);
            return new MigrationRunReport(
                    OrchestratorState.NEEDS_HUMAN_REVIEW,
                    history,
                    manifest,
                    baselineResult,
                    plan,
                    currentResult,
                    repairAttempts,
                    decision,
                    null,
                    repairHistory,
                    false
            );
        }

        history.add(OrchestratorState.PR);
        log.info("Stage PR started");
        String prReference = hooks.prCreator().openPullRequest(repoPath, plan, currentResult, decision);

        history.add(OrchestratorState.COMPLETED);
        return new MigrationRunReport(
                OrchestratorState.COMPLETED,
                history,
                manifest,
                baselineResult,
                plan,
                currentResult,
                repairAttempts,
                decision,
                prReference,
                repairHistory,
                false
        );
    }

    /**
     * Compares two consecutive {@link TestRunResult}s using phase-first ordering:
     * failing to compile is strictly worse than compiling with test failures; within the
     * same phase, a strictly higher error/failure count counts as a regression.
     */
    static boolean isRegression(TestRunResult previous, TestRunResult current) {
        if (previous == null || current == null) {
            return false;
        }
        if (!previous.compiled() && current.compiled()) {
            return false;
        }
        if (previous.compiled() && !current.compiled()) {
            return true;
        }
        if (!current.compiled()) {
            return current.compilerErrors().size() > previous.compilerErrors().size();
        }
        int prevFailed = Math.max(previous.failedTests(), previous.testFailures().size());
        int currFailed = Math.max(current.failedTests(), current.testFailures().size());
        return currFailed > prevFailed;
    }

    private static boolean isPassing(TestRunResult result) {
        return result != null && result.compiled() && result.testsPassed();
    }

    @FunctionalInterface
    public interface RepairStep {
        void repair(Path repoPath, MigrationPlan plan, TestRunResult failingResult, int attempt);
    }

    @FunctionalInterface
    public interface ReviewStep {
        ReviewDecision review(Path repoPath, MigrationManifest manifest, MigrationPlan plan, TestRunResult testResult);
    }

    @FunctionalInterface
    public interface PrStep {
        String openPullRequest(Path repoPath, MigrationPlan plan, TestRunResult testResult, ReviewDecision decision);
    }

    @FunctionalInterface
    public interface CheckpointStep {
        Optional<String> capture(Path repoPath);
    }

    @FunctionalInterface
    public interface RollbackStep {
        void rollback(Path repoPath, String checkpointRef);
    }

    /**
     * Pluggable stage callbacks for OpenRewrite, AI repair, Reviewer guardrail, PR creation,
     * and Git checkpoint/rollback control during the self-healing loop.
     */
    public record PipelineHooks(
            BiConsumer<Path, MigrationPlan> deterministicRefactor,
            RepairStep aiRepair,
            ReviewStep reviewer,
            PrStep prCreator,
            CheckpointStep checkpoint,
            RollbackStep rollback
    ) {
        public PipelineHooks {
            Objects.requireNonNull(deterministicRefactor, "deterministicRefactor must not be null");
            Objects.requireNonNull(aiRepair, "aiRepair must not be null");
            Objects.requireNonNull(reviewer, "reviewer must not be null");
            Objects.requireNonNull(prCreator, "prCreator must not be null");
            Objects.requireNonNull(checkpoint, "checkpoint must not be null");
            Objects.requireNonNull(rollback, "rollback must not be null");
        }

        public PipelineHooks(
                BiConsumer<Path, MigrationPlan> deterministicRefactor,
                RepairStep aiRepair,
                ReviewStep reviewer,
                PrStep prCreator
        ) {
            this(
                    deterministicRefactor,
                    aiRepair,
                    reviewer,
                    prCreator,
                    repo -> Optional.empty(),
                    (repo, checkpointRef) -> {}
            );
        }

        public static PipelineHooks noop() {
            return new PipelineHooks(
                    (repo, plan) -> {},
                    (repo, plan, failure, attempt) -> {},
                    (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                    (repo, plan, result, decision) -> "stub://pr/week3-dry-run"
            );
        }
    }
}
