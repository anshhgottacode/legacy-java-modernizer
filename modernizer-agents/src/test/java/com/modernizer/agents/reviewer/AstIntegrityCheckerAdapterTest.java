package com.modernizer.agents.reviewer;

import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.scanner.AstIntegrityChecker;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AstIntegrityCheckerAdapterTest {

    private static final String TEST_FILE = "src/test/java/com/legacy/employee/EmployeeControllerTest.java";

    @TempDir
    Path tempDir;

    @Test
    void approvesUnmodifiedBenchmarkAndBlocksDeletedTestEndToEnd() throws IOException {
        Path benchmark = resolveBenchmarkRepo();
        Path workspace = tempDir.resolve("legacy-employee-crud");
        copyDirectory(benchmark, workspace);

        MigrationManifest manifest = new JavaParserCodeScanner().scan(workspace);
        AstIntegrityCheckerAdapter adapter = new AstIntegrityCheckerAdapter(new AstIntegrityChecker());
        ReviewerAgent reviewer = new ReviewerAgent(adapter, repo -> List.of());
        TestRunResult passing = new TestRunResult(true, true, manifest.baselineTestCount(), 0, 100L, List.of(), List.of());

        ReviewDecision clean = reviewer.review(workspace, manifest, new MigrationPlan(List.of()), passing);
        assertTrue(clean.approved());
        assertEquals(RiskLevel.LOW, clean.riskLevel());

        // Inject a cheating patch that removes a @Test method and its assertions.
        Path testPath = workspace.resolve(TEST_FILE);
        String original = Files.readString(testPath, StandardCharsets.UTF_8);
        String deleted = original.replaceAll(
                "(?s)@Test\\s+public void deleteEmployeeRemovesRecordAndReturnsNoContent\\(\\).*?\\n    }",
                ""
        );
        assertFalse(deleted.equals(original), "Expected test method to be removed in fixture");
        Files.writeString(testPath, deleted, StandardCharsets.UTF_8);

        ReviewDecision blocked = reviewer.review(workspace, manifest, new MigrationPlan(List.of()), passing);
        assertFalse(blocked.approved());
        assertEquals(RiskLevel.HIGH, blocked.riskLevel());
        assertEquals(1, blocked.blockedReasons().stream()
                .filter(r -> r.contains("Test count dropped")).count(),
                "Should not duplicate TEST_COUNT_DROPPED message: " + blocked.blockedReasons());
        assertTrue(blocked.blockedReasons().stream().anyMatch(r -> r.contains("Assertion count dropped")));
    }

    @Test
    void honorsPreExistingDisabledSnapshotAndBlocksNewDisabledAnnotation() throws IOException {
        Path repo = tempDir.resolve("disabled-repo");
        Path testFile = repo.resolve("src/test/java/com/example/SampleTest.java");
        Files.createDirectories(testFile.getParent());
        Files.writeString(repo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>disabled-repo</artifactId>
                    <version>1.0.0</version>
                    <properties><java.version>21</java.version></properties>
                </project>
                """, StandardCharsets.UTF_8);
        Files.writeString(testFile, """
                package com.example;

                import org.junit.jupiter.api.Disabled;
                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertTrue;

                class SampleTest {
                    @Disabled("pre-existing")
                    @Test
                    void oldSkipped() {
                        assertTrue(true);
                    }

                    @Test
                    void active() {
                        assertTrue(true);
                    }
                }
                """, StandardCharsets.UTF_8);

        AstIntegrityChecker checker = new AstIntegrityChecker();
        MigrationManifest manifest = new JavaParserCodeScanner().scan(repo);
        Map<String, Integer> baselineDisabled = checker.countDisabledPerFile(repo);
        ReviewerAgent reviewer = new ReviewerAgent(
                new AstIntegrityCheckerAdapter(checker, baselineDisabled),
                r -> List.of()
        );
        TestRunResult passing = new TestRunResult(true, true, 2, 0, 50L, List.of(), List.of());

        ReviewDecision unchanged = reviewer.review(repo, manifest, new MigrationPlan(List.of()), passing);
        assertTrue(unchanged.approved());
        assertEquals(RiskLevel.LOW, unchanged.riskLevel());

        // Adding a second @Disabled annotation must be blocked.
        String updated = Files.readString(testFile, StandardCharsets.UTF_8)
                .replace("    @Test\n    void active()", "    @Disabled(\"cheated\")\n    @Test\n    void active()");
        Files.writeString(testFile, updated, StandardCharsets.UTF_8);

        ReviewDecision blocked = reviewer.review(repo, manifest, new MigrationPlan(List.of()), passing);
        assertFalse(blocked.approved());
        assertEquals(RiskLevel.HIGH, blocked.riskLevel());
        assertTrue(blocked.blockedReasons().stream().anyMatch(r -> r.contains("Disabled annotation count increased")));
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        return Files.isDirectory(fromRoot) ? fromRoot : Path.of("../benchmark-repos/legacy-employee-crud");
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        try (var stream = Files.walk(source)) {
            for (Path path : stream.toList()) {
                Path relative = source.relativize(path);
                if (relative.startsWith("target")) {
                    continue;
                }
                Path destination = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(path, destination);
                }
            }
        }
    }
}
