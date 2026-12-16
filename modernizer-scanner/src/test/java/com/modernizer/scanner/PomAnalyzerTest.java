package com.modernizer.scanner;

import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.IssueCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PomAnalyzerTest {

    private final PomAnalyzer analyzer = new PomAnalyzer();

    @Test
    void extractsLegacyVersionsAndIssuesFromBenchmarkRepo() {
        Path benchmarkRepo = resolveBenchmarkRepo();

        PomAnalyzer.PomAnalysisResult result = analyzer.analyze(benchmarkRepo);

        assertEquals("1.8", result.javaVersion());
        assertEquals("2.7.18", result.springBootVersion());
        assertEquals(2, result.issues().size());
        assertTrue(result.issues().stream().allMatch(issue ->
                issue.category() == IssueCategory.POM_DEPENDENCY && "pom.xml".equals(issue.filePath())));
        assertTrue(result.issues().stream().anyMatch(issue -> "java.version:1.8".equals(issue.symbol())));
        assertTrue(result.issues().stream().anyMatch(issue -> "spring-boot-starter-parent:2.7.18".equals(issue.symbol())));
    }

    @Test
    void detectsCompilerSourceFallbackWithoutParent(@TempDir Path tempRepo) throws IOException {
        Files.writeString(tempRepo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>plain-legacy</artifactId>
                    <version>1.0.0</version>
                    <properties>
                        <maven.compiler.source>11</maven.compiler.source>
                        <maven.compiler.target>11</maven.compiler.target>
                    </properties>
                </project>
                """);

        PomAnalyzer.PomAnalysisResult result = analyzer.analyze(tempRepo);

        assertEquals("11", result.javaVersion());
        assertEquals("none", result.springBootVersion());
        assertEquals(1, result.issues().size());
        CodeIssue issue = result.issues().get(0);
        assertEquals(IssueCategory.POM_DEPENDENCY, issue.category());
        assertEquals("java.version:11", issue.symbol());
    }

    @Test
    void emitsNoIssuesForModernJava21AndSpringBoot3Repo(@TempDir Path tempRepo) throws IOException {
        Files.writeString(tempRepo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-parent</artifactId>
                        <version>3.4.1</version>
                    </parent>
                    <groupId>com.example</groupId>
                    <artifactId>modern-app</artifactId>
                    <version>1.0.0</version>
                    <properties>
                        <java.version>21</java.version>
                    </properties>
                </project>
                """);

        PomAnalyzer.PomAnalysisResult result = analyzer.analyze(tempRepo);

        assertEquals("21", result.javaVersion());
        assertEquals("3.4.1", result.springBootVersion());
        assertTrue(result.issues().isEmpty());
    }

    @Test
    void throwsClearErrorsForMissingOrMalformedPom(@TempDir Path tempRepo) throws IOException {
        assertThrows(IllegalArgumentException.class, () -> analyzer.analyze(tempRepo));

        Files.writeString(tempRepo.resolve("pom.xml"), "<project><broken></project>");
        assertThrows(IllegalStateException.class, () -> analyzer.analyze(tempRepo));
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos/legacy-employee-crud");
    }
}
