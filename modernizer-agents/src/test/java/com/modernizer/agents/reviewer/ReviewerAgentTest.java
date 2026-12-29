package com.modernizer.agents.reviewer;

import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReviewerAgentTest {

    private static final String TEST_FILE = "src/test/java/com/example/EmployeeControllerTest.java";
    private static final String SECURITY_FILE = "src/main/java/com/example/SecurityConfig.java";

    @TempDir
    Path tempDir;

    @Test
    void approvesCleanMigrationWithinPlanScopeAsLowRisk() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of("pom.xml", SECURITY_FILE, TEST_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(5, Map.of(TEST_FILE, 10), List.of(), List.of());

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> List.of("pom.xml", SECURITY_FILE)
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertTrue(decision.approved());
        assertEquals(RiskLevel.LOW, decision.riskLevel());
        assertTrue(decision.blockedReasons().isEmpty());
        assertTrue(decision.humanReviewWarnings().isEmpty());
    }

    @Test
    void rejectsDeletedTestAndDroppedAssertionsWithHighRiskAndSkipsScopeCheck() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(TEST_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(
                4,
                Map.of(TEST_FILE, 7),
                List.of(TEST_FILE + "#deleteEmployeeRemovesRecordAndReturnsNoContent"),
                List.of()
        );
        AtomicBoolean changedFilesCalled = new AtomicBoolean(false);

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> {
                    changedFilesCalled.set(true);
                    return List.of("src/main/java/Unrelated.java");
                }
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertFalse(changedFilesCalled.get(), "Hard integrity rejection must short-circuit before scope check");
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Test count dropped: 5 -> 4")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Assertion count dropped")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Removed test method")));
    }

    @Test
    void rejectsAddedDisabledAnnotationEvenWhenCountsMatch() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(TEST_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(
                5,
                Map.of(TEST_FILE, 10),
                List.of(),
                List.of(TEST_FILE + "#shouldReturnForbidden (@Disabled)")
        );

        ReviewerAgent reviewer = new ReviewerAgent((repo, m) -> integrity, repo -> List.of(TEST_FILE));

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertEquals(1, decision.blockedReasons().size());
        assertTrue(decision.blockedReasons().getFirst().contains("Disabled/ignored test added"));
    }

    @Test
    void rejectsMissingBaselineTestFileWhenAssertionsExpected() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(TEST_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(5, Map.of(), List.of(), List.of());

        ReviewerAgent reviewer = new ReviewerAgent((repo, m) -> integrity, repo -> List.of(TEST_FILE));

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertTrue(decision.blockedReasons().getFirst().contains("Baseline test file missing or unscanned"));
        assertTrue(decision.blockedReasons().getFirst().contains("10 -> 0 assertions"));
    }

    @Test
    void failsClosedWhenIntegrityCheckerReturnsNullOrTestsDidNotPass() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(TEST_FILE));
        ReviewerAgent reviewer = new ReviewerAgent((repo, m) -> null, repo -> List.of());

        TestRunResult failedTests = new TestRunResult(true, false, 5, 1, 100L, List.of(), List.of());
        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, failedTests);

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("did not compile and pass")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("returned no report")));
    }

    @Test
    void flagsOutOfPlanFilesAsMediumRiskAndNormalizesWindowsPaths() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of("./" + SECURITY_FILE.replace('/', '\\')));
        TestIntegrityReport integrity = new TestIntegrityReport(
                5,
                Map.of(TEST_FILE.replace('/', '\\'), 10),
                List.of(),
                List.of()
        );

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> List.of(
                        SECURITY_FILE,
                        "src\\main\\java\\com\\example\\ExtraController.java",
                        "src/main/java/com/example/ExtraController.java",
                        "pom.xml"
                )
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertTrue(decision.approved());
        assertEquals(RiskLevel.MEDIUM, decision.riskLevel());
        assertTrue(decision.blockedReasons().isEmpty());
        assertEquals(
                List.of(
                        "Modified outside MigrationPlan scope: pom.xml",
                        "Modified outside MigrationPlan scope: src/main/java/com/example/ExtraController.java"
                ),
                decision.humanReviewWarnings()
        );
    }

    @Test
    void shortCircuitsSemanticReviewerWhenDeterministicIntegrityFails() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(SECURITY_FILE, TEST_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(4, Map.of(TEST_FILE, 8), List.of(), List.of());
        SemanticDiffReviewer semanticReviewer = mock(SemanticDiffReviewer.class);

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> List.of(SECURITY_FILE),
                semanticReviewer
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        verifyNoInteractions(semanticReviewer);
    }

    @Test
    void rejectsWhenSemanticReviewerFindsBlockingRegressionAndKeepsScopeWarnings() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(SECURITY_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(5, Map.of(TEST_FILE, 10), List.of(), List.of());
        SemanticDiffReviewer semanticReviewer = mock(SemanticDiffReviewer.class);
        when(semanticReviewer.review(any(Path.class), anyList())).thenReturn(new SemanticReviewResult(
                RiskLevel.HIGH,
                List.of("Role downgraded from ADMIN to USER"),
                List.of("Verify CSRF policy")
        ));

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> List.of(SECURITY_FILE, "pom.xml"),
                semanticReviewer
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertEquals(List.of("Semantic regression: Role downgraded from ADMIN to USER"), decision.blockedReasons());
        assertEquals(
                List.of(
                        "Modified outside MigrationPlan scope: pom.xml",
                        "Semantic warning: Verify CSRF policy"
                ),
                decision.humanReviewWarnings()
        );
        verify(semanticReviewer).review(tempDir, List.of(SECURITY_FILE, "pom.xml"));
    }

    @Test
    void approvesWithAggregatedMediumRiskWhenSemanticReviewerReturnsWarningsOrNull() {
        MigrationManifest manifest = manifest(5, Map.of(TEST_FILE, 10));
        MigrationPlan plan = planWithTargets(List.of(SECURITY_FILE));
        TestIntegrityReport integrity = new TestIntegrityReport(5, Map.of(TEST_FILE, 10), List.of(), List.of());
        SemanticDiffReviewer semanticReviewer = mock(SemanticDiffReviewer.class);
        when(semanticReviewer.review(any(Path.class), anyList())).thenReturn(null);

        ReviewerAgent reviewer = new ReviewerAgent(
                (repo, m) -> integrity,
                repo -> List.of(SECURITY_FILE),
                semanticReviewer
        );

        ReviewDecision decision = reviewer.review(tempDir, manifest, plan, passingResult());

        assertTrue(decision.approved());
        assertEquals(RiskLevel.MEDIUM, decision.riskLevel());
        assertTrue(decision.blockedReasons().isEmpty());
        assertEquals(1, decision.humanReviewWarnings().size());
        assertTrue(decision.humanReviewWarnings().getFirst().contains("returned no result"));
    }

    private static MigrationManifest manifest(int baselineTests, Map<String, Integer> assertions) {
        return new MigrationManifest(
                "benchmark-repos/legacy-employee-crud",
                "8",
                "2.7.18",
                List.of(),
                baselineTests,
                assertions
        );
    }

    private static MigrationPlan planWithTargets(List<String> targetFiles) {
        return new MigrationPlan(List.of(
                new MigrationStep(1, "Migrate repo", StepStrategy.AI_SEMANTIC_REFACTOR, "Upgrade", targetFiles)
        ));
    }

    private static TestRunResult passingResult() {
        return new TestRunResult(true, true, 5, 0, 250L, List.of(), List.of());
    }
}
