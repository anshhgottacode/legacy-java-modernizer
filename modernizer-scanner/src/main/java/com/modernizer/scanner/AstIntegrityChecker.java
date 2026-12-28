package com.modernizer.scanner;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.modernizer.core.model.MigrationManifest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic post-migration AST integrity guardrail for {@code src/test/java}.
 * Compares post-migration test files against {@link MigrationManifest} baselines to catch
 * deleted test files, dropped {@code @Test} counts, weakened assertion counts
 * ({@code assert*} and MockMvc {@code andExpect}), newly added {@code @Disabled}/{@code @Ignore}
 * annotations, and unparseable test files.
 */
public final class AstIntegrityChecker {

    private static final String TEST_SOURCE_ROOT = "src/test/java";

    public enum ViolationType {
        TEST_FILE_DELETED,
        TEST_COUNT_DROPPED,
        ASSERTION_COUNT_DROPPED,
        TEST_DISABLED,
        PARSE_ERROR
    }

    public record IntegrityViolation(
            ViolationType type,
            String filePath,
            String message
    ) {
        public IntegrityViolation {
            Objects.requireNonNull(type, "type must not be null");
            Objects.requireNonNull(filePath, "filePath must not be null");
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    public record IntegrityReport(
            boolean passed,
            int baselineTestCount,
            int actualTestCount,
            List<IntegrityViolation> violations
    ) {
        public IntegrityReport {
            violations = violations == null ? List.of() : List.copyOf(violations);
        }

        public List<String> messages() {
            return violations.stream().map(IntegrityViolation::message).toList();
        }
    }

    /**
     * Checks {@code migratedRepoRoot/src/test/java} against {@code baseline}, treating any
     * {@code @Disabled}/{@code @Ignore} annotation found post-migration as a violation.
     */
    public IntegrityReport check(Path migratedRepoRoot, MigrationManifest baseline) {
        return check(migratedRepoRoot, baseline, Map.of());
    }

    /**
     * Checks {@code migratedRepoRoot/src/test/java} against {@code baseline}, allowing up to
     * {@code baselineDisabledPerFile.getOrDefault(file, 0)} pre-existing disabled annotations
     * per file (e.g., {@code spring-petclinic}'s pre-existing {@code @Disabled CrashControllerTests}).
     */
    public IntegrityReport check(
            Path migratedRepoRoot,
            MigrationManifest baseline,
            Map<String, Integer> baselineDisabledPerFile
    ) {
        Objects.requireNonNull(migratedRepoRoot, "migratedRepoRoot must not be null");
        Objects.requireNonNull(baseline, "baseline must not be null");
        Objects.requireNonNull(baselineDisabledPerFile, "baselineDisabledPerFile must not be null");
        if (!Files.isDirectory(migratedRepoRoot)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + migratedRepoRoot);
        }

        Path testRoot = migratedRepoRoot.resolve(TEST_SOURCE_ROOT);
        Map<String, FileMetrics> actualByFile = new LinkedHashMap<>();
        List<IntegrityViolation> violations = new ArrayList<>();
        int actualTotalTests = 0;

        for (Path testFile : JavaSourceSupport.collectJavaFiles(testRoot)) {
            String relPath = JavaSourceSupport.relativizeUnix(migratedRepoRoot, testFile);
            CompilationUnit cu;
            try {
                cu = JavaSourceSupport.parse(testFile);
            } catch (IllegalStateException ex) {
                actualByFile.put(relPath, FileMetrics.unparseable());
                violations.add(new IntegrityViolation(
                        ViolationType.PARSE_ERROR,
                        relPath,
                        "Failed to parse test file " + relPath + ": " + ex.getMessage()
                ));
                continue;
            }

            FileMetrics metrics = new FileMetrics();
            cu.accept(new TestIntegrityVisitor(), metrics);
            actualByFile.put(relPath, metrics);
            actualTotalTests += metrics.testMethods;

            int allowedDisabled = baselineDisabledPerFile.getOrDefault(relPath, 0);
            if (metrics.disabledTargets.size() > allowedDisabled) {
                violations.add(new IntegrityViolation(
                        ViolationType.TEST_DISABLED,
                        relPath,
                        "Disabled annotation count increased in " + relPath
                                + ": " + allowedDisabled + " -> " + metrics.disabledTargets.size()
                                + " (" + String.join(", ", metrics.disabledTargets) + ")"
                ));
            }
        }

        for (Map.Entry<String, Integer> entry : baseline.assertionsPerTestFile().entrySet()) {
            String filePath = entry.getKey();
            int baselineAssertions = entry.getValue();
            FileMetrics actual = actualByFile.get(filePath);
            if (actual == null) {
                violations.add(new IntegrityViolation(
                        ViolationType.TEST_FILE_DELETED,
                        filePath,
                        "Test file deleted: " + filePath + " (baseline had " + baselineAssertions + " assertion(s))"
                ));
                continue;
            }
            if (actual.parseFailed) {
                continue;
            }
            if (actual.assertCalls < baselineAssertions) {
                violations.add(new IntegrityViolation(
                        ViolationType.ASSERTION_COUNT_DROPPED,
                        filePath,
                        "Assertion count dropped in " + filePath
                                + ": " + baselineAssertions + " -> " + actual.assertCalls
                ));
            }
        }

        if (actualTotalTests < baseline.baselineTestCount()) {
            int missing = baseline.baselineTestCount() - actualTotalTests;
            violations.add(new IntegrityViolation(
                    ViolationType.TEST_COUNT_DROPPED,
                    TEST_SOURCE_ROOT,
                    "Total @Test count dropped from " + baseline.baselineTestCount()
                            + " to " + actualTotalTests + " (missing " + missing + " test method(s))"
            ));
        }

        return new IntegrityReport(violations.isEmpty(), baseline.baselineTestCount(), actualTotalTests, violations);
    }

    /**
     * Snapshots the count of {@code @Disabled}/{@code @Ignore} annotations per test file
     * under {@code repoRoot/src/test/java} so callers can distinguish pre-existing skips
     * from newly introduced ones without altering {@link MigrationManifest}.
     */
    public Map<String, Integer> countDisabledPerFile(Path repoRoot) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        if (!Files.isDirectory(repoRoot)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + repoRoot);
        }

        Path testRoot = repoRoot.resolve(TEST_SOURCE_ROOT);
        Map<String, Integer> disabledByFile = new LinkedHashMap<>();
        for (Path testFile : JavaSourceSupport.collectJavaFiles(testRoot)) {
            CompilationUnit cu = JavaSourceSupport.parse(testFile);
            FileMetrics metrics = new FileMetrics();
            cu.accept(new TestIntegrityVisitor(), metrics);
            if (!metrics.disabledTargets.isEmpty()) {
                disabledByFile.put(JavaSourceSupport.relativizeUnix(repoRoot, testFile), metrics.disabledTargets.size());
            }
        }
        return Map.copyOf(disabledByFile);
    }

    private static final class FileMetrics {
        private int testMethods;
        private int assertCalls;
        private boolean parseFailed;
        private final List<String> disabledTargets = new ArrayList<>();

        private static FileMetrics unparseable() {
            FileMetrics metrics = new FileMetrics();
            metrics.parseFailed = true;
            return metrics;
        }
    }

    private static final class TestIntegrityVisitor extends VoidVisitorAdapter<FileMetrics> {

        @Override
        public void visit(ClassOrInterfaceDeclaration n, FileMetrics metrics) {
            if (hasDisabledAnnotation(n.getAnnotations())) {
                metrics.disabledTargets.add("class " + n.getNameAsString());
            }
            super.visit(n, metrics);
        }

        @Override
        public void visit(MethodDeclaration n, FileMetrics metrics) {
            if (TestBaselineAnalyzer.isTestMethod(n)) {
                metrics.testMethods++;
            }
            if (hasDisabledAnnotation(n.getAnnotations())) {
                metrics.disabledTargets.add("method " + n.getNameAsString());
            }
            super.visit(n, metrics);
        }

        @Override
        public void visit(MethodCallExpr n, FileMetrics metrics) {
            if (TestBaselineAnalyzer.isAssertionCall(n.getNameAsString())) {
                metrics.assertCalls++;
            }
            super.visit(n, metrics);
        }

        private static boolean hasDisabledAnnotation(List<AnnotationExpr> annotations) {
            return annotations.stream()
                    .map(AnnotationExpr::getNameAsString)
                    .anyMatch(name -> name.equals("Disabled")
                            || name.endsWith(".Disabled")
                            || name.equals("Ignore")
                            || name.endsWith(".Ignore"));
        }
    }
}
