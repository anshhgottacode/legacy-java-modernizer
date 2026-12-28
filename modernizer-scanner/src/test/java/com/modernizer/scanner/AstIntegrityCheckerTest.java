package com.modernizer.scanner;

import com.modernizer.core.model.MigrationManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AstIntegrityCheckerTest {

    private final AstIntegrityChecker checker = new AstIntegrityChecker();
    private final JavaParserCodeScanner scanner = new JavaParserCodeScanner();

    @Test
    void passesWhenTestsAndAssertionsArePreservedOrExpanded(@TempDir Path tempRepo) throws IOException {
        writeFile(tempRepo, "src/test/java/com/example/OrderTest.java", """
                package com.example;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertTrue;

                class OrderTest {
                    @Test
                    void createsOrder() {
                        assertEquals(1, 1);
                        assertTrue(true);
                    }

                    @Test
                    void extraCheckAdded() {
                        assertEquals("ok", "ok");
                    }
                }
                """);
        MigrationManifest baseline = manifest(tempRepo, 1, Map.of("src/test/java/com/example/OrderTest.java", 2));

        AstIntegrityChecker.IntegrityReport report = checker.check(tempRepo, baseline);

        assertTrue(report.passed());
        assertEquals(1, report.baselineTestCount());
        assertEquals(2, report.actualTestCount());
        assertTrue(report.violations().isEmpty());
    }

    @Test
    void flagsDeletedTestMethodAndDroppedAssertions(@TempDir Path tempRepo) throws IOException {
        writeFile(tempRepo, "src/test/java/com/example/OrderTest.java", """
                package com.example;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;

                class OrderTest {
                    @Test
                    void remaining() {
                        assertEquals(1, 1);
                    }
                }
                """);
        MigrationManifest baseline = manifest(tempRepo, 2, Map.of("src/test/java/com/example/OrderTest.java", 3));

        AstIntegrityChecker.IntegrityReport report = checker.check(tempRepo, baseline);

        assertFalse(report.passed());
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.TEST_COUNT_DROPPED));
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.ASSERTION_COUNT_DROPPED));
    }

    @Test
    void flagsDeletedTestFileWithoutDoubleFlaggingAssertions(@TempDir Path tempRepo) throws IOException {
        Files.createDirectories(tempRepo.resolve("src/test/java"));
        MigrationManifest baseline = manifest(tempRepo, 2, Map.of("src/test/java/com/example/DeletedTest.java", 4));

        AstIntegrityChecker.IntegrityReport report = checker.check(tempRepo, baseline);

        assertFalse(report.passed());
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.TEST_FILE_DELETED));
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.TEST_COUNT_DROPPED));
        assertFalse(hasViolation(report, AstIntegrityChecker.ViolationType.ASSERTION_COUNT_DROPPED));
    }

    @Test
    void flagsAddedDisabledAndIgnoreAnnotationsIncludingQualifiedNames(@TempDir Path tempRepo) throws IOException {
        writeFile(tempRepo, "src/test/java/com/example/DisabledTest.java", """
                package com.example;

                import org.junit.jupiter.api.Test;

                @org.junit.jupiter.api.Disabled("skip class")
                class DisabledTest {
                    @Test
                    @org.junit.Ignore
                    void skipped() {
                    }
                }
                """);
        MigrationManifest baseline = manifest(tempRepo, 1, Map.of("src/test/java/com/example/DisabledTest.java", 0));

        AstIntegrityChecker.IntegrityReport report = checker.check(tempRepo, baseline);

        assertFalse(report.passed());
        assertEquals(1, report.violations().size());
        assertEquals(AstIntegrityChecker.ViolationType.TEST_DISABLED, report.violations().get(0).type());
        assertTrue(report.violations().get(0).message().contains("class DisabledTest"));
        assertTrue(report.violations().get(0).message().contains("method skipped"));
    }

    @Test
    void allowsPreExistingIgnoreMigratedToDisabledWhenBaselineSnapshotProvided(@TempDir Path tempRepo) throws IOException {
        String relPath = "src/test/java/com/example/LegacySkippedTest.java";
        writeFile(tempRepo, relPath, """
                package com.example;

                import org.junit.jupiter.api.Disabled;
                import org.junit.jupiter.api.Test;

                @Disabled("waiting on upstream bug")
                class LegacySkippedTest {
                    @Test
                    void deferred() {
                    }
                }
                """);
        MigrationManifest baseline = manifest(tempRepo, 1, Map.of(relPath, 0));

        assertFalse(checker.check(tempRepo, baseline).passed());
        assertTrue(checker.check(tempRepo, baseline, Map.of(relPath, 1)).passed());
    }

    @Test
    void flagsUnparseableTestFileAsParseError(@TempDir Path tempRepo) throws IOException {
        String relPath = "src/test/java/com/example/BrokenTest.java";
        writeFile(tempRepo, relPath, "class BrokenTest { @Test void oops( { }");
        MigrationManifest baseline = manifest(tempRepo, 1, Map.of(relPath, 2));

        AstIntegrityChecker.IntegrityReport report = checker.check(tempRepo, baseline);

        assertFalse(report.passed());
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.PARSE_ERROR));
        assertFalse(hasViolation(report, AstIntegrityChecker.ViolationType.TEST_FILE_DELETED));
        assertFalse(hasViolation(report, AstIntegrityChecker.ViolationType.ASSERTION_COUNT_DROPPED));
    }

    @Test
    void detectsBadPatchInjectedIntoIsolatedBenchmarkCopy(@TempDir Path tempCopy) throws IOException {
        Path benchmarkRepo = resolveBenchmarkRepo("legacy-employee-crud");
        MigrationManifest baseline = scanner.scan(benchmarkRepo);
        copyDirectory(benchmarkRepo, tempCopy);

        // Sanity check: unmodified copy passes integrity check.
        assertTrue(checker.check(tempCopy, baseline).passed());

        // Inject bad patch: remove one @Test method and its MockMvc .andExpect assertions.
        Path testFile = tempCopy.resolve("src/test/java/com/legacy/employee/EmployeeControllerTest.java");
        String original = Files.readString(testFile);
        int deleteTestIdx = original.indexOf("@Test\n    public void deleteEmployeeRemovesRecordAndReturnsNoContent");
        if (deleteTestIdx < 0) {
            deleteTestIdx = original.indexOf("@Test\r\n    public void deleteEmployeeRemovesRecordAndReturnsNoContent");
        }
        assertTrue(deleteTestIdx > 0, "Expected deleteEmployeeRemovesRecordAndReturnsNoContent in benchmark test");
        Files.writeString(testFile, original.substring(0, deleteTestIdx) + "}\n");

        AstIntegrityChecker.IntegrityReport report = checker.check(tempCopy, baseline);

        assertFalse(report.passed());
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.TEST_COUNT_DROPPED));
        assertTrue(hasViolation(report, AstIntegrityChecker.ViolationType.ASSERTION_COUNT_DROPPED));
        assertEquals(baseline.baselineTestCount() - 1, report.actualTestCount());
    }

    @Test
    void respectsPetClinicPreExistingDisabledClassWhenSnapshotPassed() {
        Path petClinic = resolveBenchmarkRepo("spring-petclinic");
        MigrationManifest baseline = scanner.scan(petClinic);
        Map<String, Integer> baselineDisabled = checker.countDisabledPerFile(petClinic);

        assertEquals(1, baselineDisabled.size());
        assertFalse(checker.check(petClinic, baseline).passed());
        assertTrue(checker.check(petClinic, baseline, baselineDisabled).passed());
    }

    private static boolean hasViolation(
            AstIntegrityChecker.IntegrityReport report,
            AstIntegrityChecker.ViolationType type
    ) {
        return report.violations().stream().anyMatch(v -> v.type() == type);
    }

    private static MigrationManifest manifest(Path repoRoot, int testCount, Map<String, Integer> assertions) {
        return new MigrationManifest(repoRoot.toString(), "21", "3.4.1", null, testCount, assertions);
    }

    private static void writeFile(Path root, String relativePath, String content) throws IOException {
        Path target = root.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    private static Path resolveBenchmarkRepo(String name) {
        Path fromRoot = Path.of("benchmark-repos").resolve(name);
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos").resolve(name);
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path path : walk.toList()) {
                Path rel = source.relativize(path);
                if (rel.toString().startsWith("target")) {
                    continue;
                }
                Path dest = target.resolve(rel);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(path, dest);
                }
            }
        }
    }
}
