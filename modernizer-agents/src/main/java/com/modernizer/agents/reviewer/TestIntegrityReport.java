package com.modernizer.agents.reviewer;

import java.util.List;
import java.util.Map;

/**
 * Post-migration test-integrity snapshot consumed by {@link ReviewerAgent}.
 * Acts as a lightweight seam in {@code modernizer-agents} so Partner A's
 * {@code AstIntegrityChecker} can plug in without modifying {@code modernizer-core}.
 */
public record TestIntegrityReport(
        int currentTestCount,
        Map<String, Integer> currentAssertionsPerTestFile,
        List<String> removedTestMethods,
        List<String> addedDisabledAnnotations,
        List<String> additionalViolations
) {
    public TestIntegrityReport {
        currentAssertionsPerTestFile = currentAssertionsPerTestFile == null
                ? Map.of()
                : Map.copyOf(currentAssertionsPerTestFile);
        removedTestMethods = removedTestMethods == null ? List.of() : List.copyOf(removedTestMethods);
        addedDisabledAnnotations = addedDisabledAnnotations == null
                ? List.of()
                : List.copyOf(addedDisabledAnnotations);
        additionalViolations = additionalViolations == null ? List.of() : List.copyOf(additionalViolations);
    }

    public TestIntegrityReport(
            int currentTestCount,
            Map<String, Integer> currentAssertionsPerTestFile,
            List<String> removedTestMethods,
            List<String> addedDisabledAnnotations
    ) {
        this(currentTestCount, currentAssertionsPerTestFile, removedTestMethods, addedDisabledAnnotations, List.of());
    }
}
