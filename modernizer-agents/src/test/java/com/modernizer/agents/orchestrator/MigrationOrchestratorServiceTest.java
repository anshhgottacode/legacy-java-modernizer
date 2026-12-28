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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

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

    @Test
    void usesPhaseFirstComparisonSoCompileFixIsProgressAndCompileBreakIsRegression() {
        TestRunResult compileFailTwo = new TestRunResult(
                false, false, 0, 0, 500L,
                List.of(
                        new CompilerError("A.java", 1, 1, "err1"),
                        new CompilerError("B.java", 2, 1, "err2")
                ),
                List.of()
        );
        TestRunResult compileFailOne = new TestRunResult(
                false, false, 0, 0, 500L,
                List.of(new CompilerError("A.java", 1, 1, "err1")),
                List.of()
        );
        TestRunResult testFailThree = new TestRunResult(
                true, false, 5, 3, 700L,
                List.of(),
                List.of(
                        new TestFailure("T", "t1", "m1", "AssertionError"),
                        new TestFailure("T", "t2", "m2", "AssertionError"),
                        new TestFailure("T", "t3", "m3", "AssertionError")
                )
        );
        TestRunResult testFailOne = new TestRunResult(
                true, false, 5, 1, 700L,
                List.of(),
                List.of(new TestFailure("T", "t1", "m1", "AssertionError"))
        );

        assertFalse(MigrationOrchestratorService.isRegression(compileFailTwo, testFailThree));
        assertTrue(MigrationOrchestratorService.isRegression(testFailThree, compileFailOne));
        assertTrue(MigrationOrchestratorService.isRegression(compileFailOne, compileFailTwo));
        assertFalse(MigrationOrchestratorService.isRegression(compileFailTwo, compileFailOne));
        assertFalse(MigrationOrchestratorService.isRegression(compileFailTwo, compileFailTwo));
        assertFalse(MigrationOrchestratorService.isRegression(testFailThree, testFailOne));
        assertTrue(MigrationOrchestratorService.isRegression(testFailOne, testFailThree));
    }

    @Test
    void rollsBackToPreStreakCheckpointAfterTwoConsecutiveRegressions() {
        TestRunResult baselinePass = new TestRunResult(true, true, 5, 0, 1000L, List.of(), List.of());
        TestRunResult err1 = compileFailWithErrors(1);
        TestRunResult err2 = compileFailWithErrors(2);
        TestRunResult err4 = compileFailWithErrors(4);

        List<TestRunResult> scripted = List.of(baselinePass, err1, err2, err4);
        List<Integer> calls = new ArrayList<>();
        TestRunner runner = (repo, javaVersion) -> {
            int idx = calls.size();
            calls.add(javaVersion);
            return scripted.get(idx);
        };

        AtomicReference<String> currentSha = new AtomicReference<>("sha-0");
        AtomicReference<String> rolledBackTo = new AtomicReference<>();
        AtomicBoolean reviewerCalled = new AtomicBoolean(false);
        AtomicBoolean prCalled = new AtomicBoolean(false);

        PipelineHooks hooks = new PipelineHooks(
                (repo, plan) -> {},
                (repo, plan, failure, attempt) -> currentSha.set("sha-" + attempt),
                (repo, manifest, plan, result) -> {
                    reviewerCalled.set(true);
                    return new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of());
                },
                (repo, plan, result, decision) -> {
                    prCalled.set(true);
                    return "should-not-happen";
                },
                repo -> Optional.of(currentSha.get()),
                (repo, sha) -> rolledBackTo.set(sha)
        );

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                runner,
                manifest -> samplePlan(),
                hooks,
                4
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.NEEDS_HUMAN_REVIEW, report.finalState());
        assertEquals(2, report.repairAttempts());
        assertTrue(report.rolledBack());
        assertEquals("sha-0", rolledBackTo.get());
        assertFalse(reviewerCalled.get());
        assertFalse(prCalled.get());
        assertEquals(
                List.of(
                        new RepairIterationMetric(0, false, 1, 0, false),
                        new RepairIterationMetric(1, false, 2, 0, true),
                        new RepairIterationMetric(2, false, 4, 0, true)
                ),
                report.repairHistory()
        );
    }

    @Test
    void resetsRegressionStreakWhenAttemptImproves() {
        TestRunResult baselinePass = new TestRunResult(true, true, 5, 0, 1000L, List.of(), List.of());
        TestRunResult err2 = compileFailWithErrors(2);
        TestRunResult err3 = compileFailWithErrors(3);
        TestRunResult err5 = compileFailWithErrors(5);

        List<TestRunResult> scripted = List.of(baselinePass, err2, err3, err2, err5);
        List<Integer> calls = new ArrayList<>();
        TestRunner runner = (repo, javaVersion) -> {
            int idx = calls.size();
            calls.add(javaVersion);
            return scripted.get(idx);
        };

        AtomicReference<String> currentSha = new AtomicReference<>("sha-0");
        AtomicBoolean rollbackCalled = new AtomicBoolean(false);

        PipelineHooks hooks = new PipelineHooks(
                (repo, plan) -> {},
                (repo, plan, failure, attempt) -> currentSha.set("sha-" + attempt),
                (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                (repo, plan, result, decision) -> "should-not-happen",
                repo -> Optional.of(currentSha.get()),
                (repo, sha) -> rollbackCalled.set(true)
        );

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                runner,
                manifest -> samplePlan(),
                hooks,
                3
        );

        MigrationRunReport report = orchestrator.run(MOCK_REPO);

        assertEquals(OrchestratorState.NEEDS_HUMAN_REVIEW, report.finalState());
        assertEquals(3, report.repairAttempts());
        assertFalse(report.rolledBack());
        assertFalse(rollbackCalled.get());
        assertEquals(
                List.of(
                        new RepairIterationMetric(0, false, 2, 0, false),
                        new RepairIterationMetric(1, false, 3, 0, true),
                        new RepairIterationMetric(2, false, 2, 0, false),
                        new RepairIterationMetric(3, false, 5, 0, true)
                ),
                report.repairHistory()
        );
    }

    private static TestRunResult compileFailWithErrors(int count) {
        List<CompilerError> errors = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            errors.add(new CompilerError("File" + i + ".java", i, 1, "error " + i));
        }
        return new TestRunResult(false, false, 0, 0, 500L, errors, List.of());
    }
}
