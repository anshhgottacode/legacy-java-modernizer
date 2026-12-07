package com.modernizer.core.model;

/**
 * Structured test failure parsed from Maven Surefire XML reports.
 */
public record TestFailure(
        String testClass,
        String testMethod,
        String message,
        String stackTrace
) {
}
