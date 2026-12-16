package com.modernizer.core.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreContractsTest {

    @Test
    void migrationManifestDefensivelyCopiesCollections() {
        List<CodeIssue> mutableIssues = new ArrayList<>();
        mutableIssues.add(new CodeIssue(
                "Employee.java", 3, IssueCategory.JAVAX_NAMESPACE,
                "javax.persistence.Entity", "Replace javax.persistence with jakarta.persistence"));
        Map<String, Integer> mutableAssertions = new HashMap<>();
        mutableAssertions.put("EmployeeControllerTest.java", 8);

        MigrationManifest manifest = new MigrationManifest(
                "/repo", "1.8", "2.7.18", mutableIssues, 5, mutableAssertions);

        mutableIssues.clear();
        mutableAssertions.clear();

        assertEquals(1, manifest.issues().size());
        assertEquals(8, manifest.assertionsPerTestFile().get("EmployeeControllerTest.java"));
        assertThrows(UnsupportedOperationException.class, () -> manifest.issues().add(null));
    }

    @Test
    void nullCollectionsNormalizeToEmptyImmutableLists() {
        TestRunResult result = new TestRunResult(false, false, 0, 0, 1200L, null, null);
        ReviewDecision decision = new ReviewDecision(false, RiskLevel.HIGH, null, null);
        MigrationPlan plan = new MigrationPlan(null);
        MigrationStep step = new MigrationStep(1, "Upgrade", StepStrategy.OPENREWRITE_RECIPE, "UpgradeToJava21", null);

        assertTrue(result.compilerErrors().isEmpty());
        assertTrue(result.testFailures().isEmpty());
        assertTrue(decision.blockedReasons().isEmpty());
        assertTrue(decision.humanReviewWarnings().isEmpty());
        assertTrue(plan.orderedSteps().isEmpty());
        assertTrue(step.targetFiles().isEmpty());
    }

    @Test
    void compilerAndTestFailureEqualityByValue() {
        CompilerError err1 = new CompilerError(
                "SecurityConfig.java",
                8,
                72,
                "cannot find symbol");

        CompilerError err2 = new CompilerError(
                "SecurityConfig.java",
                8,
                72,
                "cannot find symbol");

        assertEquals(err1, err2);
        assertEquals(err1.hashCode(), err2.hashCode());
    }

@Test
void testFailureEqualityByValue() {
    TestFailure failure1 = new TestFailure(
            "EmployeeTest",
            "testCreateEmployee",
            "Expected true but was false",
            "Stack trace here"
    );

    TestFailure failure2 = new TestFailure(
            "EmployeeTest",
            "testCreateEmployee",
            "Expected true but was false",
            "Stack trace here"
    );

    assertEquals(failure1, failure2);
    assertEquals(failure1.hashCode(), failure2.hashCode());
}

@Test
void testRunResultCompilerErrorsAreImmutable() {
    TestRunResult result = new TestRunResult(
            true,
            false,
            5,
            1,
            1200L,
            List.of(),
            List.of()
    );

    assertThrows(
            UnsupportedOperationException.class,
            () -> result.compilerErrors().add(
                    new CompilerError(
                            "SecurityConfig.java",
                            8,
                            72,
                            "cannot find symbol"
                    )
            )
    );
}

}
