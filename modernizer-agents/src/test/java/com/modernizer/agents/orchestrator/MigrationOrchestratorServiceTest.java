package com.modernizer.agents.orchestrator;

import com.modernizer.agents.orchestrator.MigrationOrchestratorService.PipelineHooks;
import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.mock.MockTestRunner;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationOrchestratorServiceTest {

    private static final Path MOCK_REPO = Path.of("benchmark-repos/legacy-employee-crud");

    private static MigrationPlan samplePlan() {
        return new MigrationPlan(List.of(
                new MigrationStep(
                        1,
                        "Upgrade pom.xml",
                        StepStrategy.OPENREWRITE_RECIPE,
                        "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4",
                        List.of("pom.xml")
                ),
                new MigrationStep(
                        2,
                        "Migrate SecurityConfig",
                        StepStrategy.AI_SEMANTIC_REFACTOR,
                        "Replace WebSecurityConfigurerAdapter with SecurityFilterChain",
                        List.of("src/main/java/com/legacy/employee/config/SecurityConfig.java")
                )
        ));
    }

    @Test
    void runsHappyPathThroughCompletedState() {
        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                new MockTestRunner(),
                manifest -> samplePlan(),
                PipelineHooks.noop(),
                MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals(
                List.of(
                        OrchestratorState.SCAN,
                        OrchestratorState.BASELINE_TEST,
                        OrchestratorState.PLAN,
                        OrchestratorState.DETERMINISTIC_REFACTOR,
                        OrchestratorState.TEST_LOOP,
                        OrchestratorState.REVIEW,
                        OrchestratorState.PR,
                        OrchestratorState.COMPLETED
                ),
                report.stateHistory()
        );
        assertEquals(0, report.repairAttempts());
        assertTrue(report.baselineResult().testsPassed());
        assertTrue(report.finalTestResult().testsPassed());
        assertTrue(report.reviewDecision().approved());
        assertNotNull(report.pullRequestReference());
    }

    @Test
    void retriesTestLoopUntilTestsPassWithinMaxBound() {
        TestRunResult baselinePass = new TestRunResult(true, true, 5, 0, 1200L, List.of(), List.of());
        TestRunResult compileFail = new TestRunResult(
                false, false, 0, 0, 900L,
                List.of(new CompilerError("SecurityConfig.java", 14, 42, "cannot find symbol WebSecurityConfigurerAdapter")),
                List.of()
        );
        TestRunResult testFail = new TestRunResult(
                true, false, 5, 1, 1100L,
                List.of(),
                List.of(new TestFailure("EmployeeControllerTest", "shouldRequireAuth", "401 expected", "AssertionError"))
        );
        TestRunResult finalPass = new TestRunResult(true, true, 5, 0, 1150L, List.of(), List.of());

        List<Integer> javaVersionsInvoked = new ArrayList<>();
        List<TestRunResult> scriptedResults = List.of(baselinePass, compileFail, testFail, finalPass);
        TestRunner scriptedRunner = (repo, javaVersion) -> {
            int idx = javaVersionsInvoked.size();
            javaVersionsInvoked.add(javaVersion);
            return scriptedResults.get(idx);
        };

        List<Integer> repairAttemptNumbers = new ArrayList<>();
        PipelineHooks hooks = new PipelineHooks(
                (repo, plan) -> {},
                (repo, plan, failure, attempt) -> repairAttemptNumbers.add(attempt),
                (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                (repo, plan, result, decision) -> "https://github.com/org/repo/pull/42"
        );

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                scriptedRunner,
                manifest -> samplePlan(),
                hooks,
                3
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals(2, report.repairAttempts());
        assertEquals(List.of(1, 2), repairAttemptNumbers);
        assertEquals(List.of(8, 21, 21, 21), javaVersionsInvoked);
        assertEquals("https://github.com/org/repo/pull/42", report.pullRequestReference());
    }

    @Test
    void flagsHumanReviewWhenTestLoopExhaustsMaxRetries() {
        TestRunResult baselinePass = new TestRunResult(true, true, 5, 0, 1200L, List.of(), List.of());
        TestRunResult compileFail = new TestRunResult(
                false, false, 0, 0, 800L,
                List.of(new CompilerError("SecurityConfig.java", 14, 1, "cannot find symbol")),
                List.of()
        );
        TestRunner alwaysFailJdk21 = (repo, javaVersion) -> javaVersion == 8 ? baselinePass : compileFail;

        AtomicBoolean reviewerCalled = new AtomicBoolean(false);
        AtomicBoolean prCalled = new AtomicBoolean(false);
        PipelineHooks hooks = new PipelineHooks(
                (repo, plan) -> {},
                (repo, plan, failure, attempt) -> {},
                (repo, manifest, plan, result) -> {
                    reviewerCalled.set(true);
                    return new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of());
                },
                (repo, plan, result, decision) -> {
                    prCalled.set(true);
                    return "should-not-happen";
                }
        );

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                alwaysFailJdk21,
                manifest -> samplePlan(),
                hooks,
                3
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.NEEDS_HUMAN_REVIEW, report.finalState());
        assertEquals(3, report.repairAttempts());
        assertFalse(reviewerCalled.get());
        assertFalse(prCalled.get());
        assertNull(report.reviewDecision());
        assertNull(report.pullRequestReference());
        assertEquals(
                List.of(
                        OrchestratorState.SCAN,
                        OrchestratorState.BASELINE_TEST,
                        OrchestratorState.PLAN,
                        OrchestratorState.DETERMINISTIC_REFACTOR,
                        OrchestratorState.TEST_LOOP,
                        OrchestratorState.NEEDS_HUMAN_REVIEW
                ),
                report.stateHistory()
        );
    }

    @Test
    void flagsHumanReviewWhenReviewerRejects() {
        AtomicBoolean prCalled = new AtomicBoolean(false);
        PipelineHooks hooks = new PipelineHooks(
                (repo, plan) -> {},
                (repo, plan, failure, attempt) -> {},
                (repo, manifest, plan, result) -> new ReviewDecision(
                        false,
                        RiskLevel.HIGH,
                        List.of("Deleted 1 @Test method in EmployeeControllerTest.java"),
                        List.of()
                ),
                (repo, plan, result, decision) -> {
                    prCalled.set(true);
                    return "should-not-happen";
                }
        );

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                new MockTestRunner(),
                manifest -> samplePlan(),
                hooks,
                3
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.NEEDS_HUMAN_REVIEW, report.finalState());
        assertFalse(prCalled.get());
        assertNotNull(report.reviewDecision());
        assertFalse(report.reviewDecision().approved());
        assertEquals(RiskLevel.HIGH, report.reviewDecision().riskLevel());
        assertNull(report.pullRequestReference());
        assertEquals(
                List.of(
                        OrchestratorState.SCAN,
                        OrchestratorState.BASELINE_TEST,
                        OrchestratorState.PLAN,
                        OrchestratorState.DETERMINISTIC_REFACTOR,
                        OrchestratorState.TEST_LOOP,
                        OrchestratorState.REVIEW,
                        OrchestratorState.NEEDS_HUMAN_REVIEW
                ),
                report.stateHistory()
        );
    }

    @Test
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new MigrationOrchestratorService(
                new MockCodeScanner(),
                new MockTestRunner(),
                manifest -> samplePlan(),
                PipelineHooks.noop(),
                -1
        ));

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                new MockTestRunner(),
                manifest -> samplePlan(),
                PipelineHooks.noop(),
                3
        );
        assertThrows(NullPointerException.class, () -> orchestrator.run(null));
    }
}
