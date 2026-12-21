package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Core orchestration state machine driving a repository through:
 * {@code SCAN -> BASELINE_TEST -> PLAN -> DETERMINISTIC_REFACTOR -> TEST_LOOP -> REVIEW -> PR}.
 */
@Service
public class MigrationOrchestratorService {

    public static final int DEFAULT_MAX_REPAIR_RETRIES = 3;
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
        MigrationManifest manifest = codeScanner.scan(repoPath);

        history.add(OrchestratorState.BASELINE_TEST);
        TestRunResult baselineResult = testRunner.runTests(repoPath, BASELINE_JAVA_VERSION);

        history.add(OrchestratorState.PLAN);
        MigrationPlan plan = planner.apply(manifest);

        history.add(OrchestratorState.DETERMINISTIC_REFACTOR);
        hooks.deterministicRefactor().accept(repoPath, plan);

        history.add(OrchestratorState.TEST_LOOP);
        TestRunResult currentResult = testRunner.runTests(repoPath, TARGET_JAVA_VERSION);
        int repairAttempts = 0;

        while (!isPassing(currentResult) && repairAttempts < maxRepairRetries) {
            repairAttempts++;
            hooks.aiRepair().repair(repoPath, plan, currentResult, repairAttempts);
            currentResult = testRunner.runTests(repoPath, TARGET_JAVA_VERSION);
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
                    null
            );
        }

        history.add(OrchestratorState.REVIEW);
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
                    null
            );
        }

        history.add(OrchestratorState.PR);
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
                prReference
        );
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

    /**
     * Pluggable stage callbacks for OpenRewrite, AI repair, Reviewer guardrail, and PR creation.
     */
    public record PipelineHooks(
            BiConsumer<Path, MigrationPlan> deterministicRefactor,
            RepairStep aiRepair,
            ReviewStep reviewer,
            PrStep prCreator
    ) {
        public PipelineHooks {
            Objects.requireNonNull(deterministicRefactor, "deterministicRefactor must not be null");
            Objects.requireNonNull(aiRepair, "aiRepair must not be null");
            Objects.requireNonNull(reviewer, "reviewer must not be null");
            Objects.requireNonNull(prCreator, "prCreator must not be null");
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
