package com.modernizer.core.model;

import java.util.List;

/**
 * Output of the isolated Docker test runner sandbox.
 */
public record TestRunResult(
        boolean compiled,
        boolean testsPassed,
        int totalTests,
        int failedTests,
        long buildDurationMs,
        List<CompilerError> compilerErrors,
        List<TestFailure> testFailures
) {
    public TestRunResult {
        compilerErrors = compilerErrors == null ? List.of() : List.copyOf(compilerErrors);
        testFailures = testFailures == null ? List.of() : List.copyOf(testFailures);
    }
}
