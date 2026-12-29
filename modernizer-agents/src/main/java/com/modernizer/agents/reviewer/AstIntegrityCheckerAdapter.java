package com.modernizer.agents.reviewer;

import com.modernizer.core.model.MigrationManifest;
import com.modernizer.scanner.AstIntegrityChecker;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Adapts Partner A's {@link AstIntegrityChecker} ({@code modernizer-scanner}) to Partner B's
 * {@link TestIntegrityChecker} port inside {@code modernizer-agents}.
 */
public final class AstIntegrityCheckerAdapter implements TestIntegrityChecker {

    private final AstIntegrityChecker delegate;
    private final Map<String, Integer> baselineDisabledPerFile;

    public AstIntegrityCheckerAdapter(AstIntegrityChecker delegate) {
        this(delegate, Map.of());
    }

    public AstIntegrityCheckerAdapter(
            AstIntegrityChecker delegate,
            Map<String, Integer> baselineDisabledPerFile
    ) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.baselineDisabledPerFile = baselineDisabledPerFile == null
                ? Map.of()
                : Map.copyOf(baselineDisabledPerFile);
    }

    @Override
    public TestIntegrityReport inspect(Path repoPath, MigrationManifest manifest) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Objects.requireNonNull(manifest, "manifest must not be null");

        AstIntegrityChecker.IntegrityReport report = delegate.check(repoPath, manifest, baselineDisabledPerFile);
        if (report.passed()) {
            return new TestIntegrityReport(
                    report.actualTestCount(),
                    manifest.assertionsPerTestFile(),
                    List.of(),
                    List.of()
            );
        }

        // Preserve Partner A's violation messages verbatim; skip TEST_COUNT_DROPPED since
        // ReviewerAgent already records count drops from actualTestCount < baselineTestCount.
        List<String> violations = report.violations().stream()
                .filter(v -> v.type() != AstIntegrityChecker.ViolationType.TEST_COUNT_DROPPED)
                .map(AstIntegrityChecker.IntegrityViolation::message)
                .toList();

        return new TestIntegrityReport(
                report.actualTestCount(),
                manifest.assertionsPerTestFile(),
                List.of(),
                List.of(),
                violations
        );
    }
}
