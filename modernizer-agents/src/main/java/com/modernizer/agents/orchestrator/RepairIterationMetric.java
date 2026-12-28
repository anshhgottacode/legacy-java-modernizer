package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.TestRunResult;

/**
 * Snapshot of compilation and test outcome for a single {@code TEST_LOOP} evaluation.
 * {@code attempt == 0} represents the initial post-OpenRewrite JDK 21 test run.
 */
public record RepairIterationMetric(
        int attempt,
        boolean compiled,
        int compilerErrorCount,
        int failedTestCount,
        boolean regressed
) {
    public static RepairIterationMetric from(int attempt, TestRunResult result, boolean regressed) {
        if (result == null) {
            return new RepairIterationMetric(attempt, false, 0, 0, regressed);
        }
        int failedTests = Math.max(result.failedTests(), result.testFailures().size());
        return new RepairIterationMetric(
                attempt,
                result.compiled(),
                result.compilerErrors().size(),
                failedTests,
                regressed
        );
    }
}
