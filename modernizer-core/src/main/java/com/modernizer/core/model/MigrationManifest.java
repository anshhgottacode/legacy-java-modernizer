package com.modernizer.core.model;

import java.util.List;
import java.util.Map;

/**
 * Output of the static code scanner: baseline versions, detected issues, and test integrity metrics.
 */
public record MigrationManifest(
        String repoPath,
        String currentJavaVersion,
        String currentSpringBootVersion,
        List<CodeIssue> issues,
        int baselineTestCount,
        Map<String, Integer> assertionsPerTestFile
) {
    public MigrationManifest {
        issues = issues == null ? List.of() : List.copyOf(issues);
        assertionsPerTestFile = assertionsPerTestFile == null ? Map.of() : Map.copyOf(assertionsPerTestFile);
    }
}
