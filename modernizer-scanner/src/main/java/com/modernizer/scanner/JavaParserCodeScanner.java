package com.modernizer.scanner;

import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.port.CodeScanner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Production {@link CodeScanner} implementation combining POM metadata analysis,
 * JavaParser AST issue scanning, and test-suite baseline metrics.
 */
public final class JavaParserCodeScanner implements CodeScanner {

    private final PomAnalyzer pomAnalyzer;
    private final JavaSourceIssueAnalyzer issueAnalyzer;
    private final TestBaselineAnalyzer testBaselineAnalyzer;

    public JavaParserCodeScanner() {
        this(new PomAnalyzer(), new JavaSourceIssueAnalyzer(), new TestBaselineAnalyzer());
    }

    public JavaParserCodeScanner(
            PomAnalyzer pomAnalyzer,
            JavaSourceIssueAnalyzer issueAnalyzer,
            TestBaselineAnalyzer testBaselineAnalyzer
    ) {
        this.pomAnalyzer = Objects.requireNonNull(pomAnalyzer, "pomAnalyzer must not be null");
        this.issueAnalyzer = Objects.requireNonNull(issueAnalyzer, "issueAnalyzer must not be null");
        this.testBaselineAnalyzer = Objects.requireNonNull(testBaselineAnalyzer, "testBaselineAnalyzer must not be null");
    }

    @Override
    public MigrationManifest scan(Path repoPath) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Path normalizedRoot = repoPath.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + normalizedRoot);
        }

        PomAnalyzer.PomAnalysisResult pomResult = pomAnalyzer.analyze(normalizedRoot);
        List<CodeIssue> sourceIssues = issueAnalyzer.scan(normalizedRoot);
        TestBaselineAnalyzer.TestBaselineResult testBaseline = testBaselineAnalyzer.analyze(normalizedRoot);

        List<CodeIssue> allIssues = new ArrayList<>(pomResult.issues().size() + sourceIssues.size());
        allIssues.addAll(pomResult.issues());
        allIssues.addAll(sourceIssues);

        return new MigrationManifest(
                normalizedRoot.toString(),
                pomResult.javaVersion(),
                pomResult.springBootVersion(),
                allIssues,
                testBaseline.totalTestCount(),
                testBaseline.assertionsPerTestFile()
        );
    }
}
