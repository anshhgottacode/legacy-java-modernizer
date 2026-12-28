package com.modernizer.scanner;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Counts baseline {@code @Test} methods and {@code assert*} calls per test file
 * under {@code src/test/java} for downstream Reviewer anti-cheat verification.
 */
public final class TestBaselineAnalyzer {

    private static final String TEST_SOURCE_ROOT = "src/test/java";

    /**
     * Aggregated test count and per-file assertion density for a repository.
     */
    public record TestBaselineResult(
            int totalTestCount,
            Map<String, Integer> assertionsPerTestFile
    ) {
        public TestBaselineResult {
            assertionsPerTestFile = assertionsPerTestFile == null ? Map.of() : Map.copyOf(assertionsPerTestFile);
        }
    }

    /**
     * Scans {@code src/test/java} under {@code repoRoot} and counts {@code @Test} methods
     * and {@code assert*} calls per test file.
     */
    public TestBaselineResult analyze(Path repoRoot) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        if (!Files.isDirectory(repoRoot)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + repoRoot);
        }

        Path testRoot = repoRoot.resolve(TEST_SOURCE_ROOT);
        int totalTests = 0;
        Map<String, Integer> assertionsByFile = new LinkedHashMap<>();

        for (Path testFile : JavaSourceSupport.collectJavaFiles(testRoot)) {
            CompilationUnit cu = JavaSourceSupport.parse(testFile);
            FileCounts counts = new FileCounts();
            cu.accept(new TestBaselineVisitor(), counts);

            totalTests += counts.testMethods;
            assertionsByFile.put(JavaSourceSupport.relativizeUnix(repoRoot, testFile), counts.assertCalls);
        }

        return new TestBaselineResult(totalTests, assertionsByFile);
    }

    private static final class FileCounts {
        private int testMethods;
        private int assertCalls;
    }

    private static final class TestBaselineVisitor extends VoidVisitorAdapter<FileCounts> {

        @Override
        public void visit(MethodDeclaration n, FileCounts counts) {
            if (isTestMethod(n)) {
                counts.testMethods++;
            }
            super.visit(n, counts);
        }

        @Override
        public void visit(MethodCallExpr n, FileCounts counts) {
            if (isAssertionCall(n.getNameAsString())) {
                counts.assertCalls++;
            }
            super.visit(n, counts);
        }
    }

    static boolean isTestMethod(MethodDeclaration method) {
        return method.getAnnotations().stream()
                .map(ann -> ann.getNameAsString())
                .anyMatch(name -> name.equals("Test") || name.endsWith(".Test"));
    }

    static boolean isAssertionCall(String methodName) {
        return methodName.startsWith("assert") || "andExpect".equals(methodName);
    }
}
