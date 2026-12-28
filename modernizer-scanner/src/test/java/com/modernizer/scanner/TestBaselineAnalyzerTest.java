package com.modernizer.scanner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestBaselineAnalyzerTest {

    private final TestBaselineAnalyzer analyzer = new TestBaselineAnalyzer();

    @Test
    void countsTestsAndAssertionsInBenchmarkRepo() {
        TestBaselineAnalyzer.TestBaselineResult result = analyzer.analyze(resolveBenchmarkRepo());

        assertEquals(5, result.totalTestCount());
        assertEquals(
                Map.of("src/test/java/com/legacy/employee/EmployeeControllerTest.java", 10),
                result.assertionsPerTestFile()
        );
    }

    @Test
    void countsAcrossMultipleTestFilesIncludingZeroAssertionTests(@TempDir Path tempRepo) throws IOException {
        Path testPkg = tempRepo.resolve("src/test/java/com/example");
        Files.createDirectories(testPkg);
        Files.writeString(testPkg.resolve("AlphaTest.java"), """
                package com.example;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertTrue;

                class AlphaTest {
                    @Test
                    void first() {
                        assertTrue(true);
                        assertEquals(2, 1 + 1);
                    }

                    @org.junit.jupiter.api.Test
                    void second() {
                        assertEquals("a", "a");
                    }
                }
                """);
        Files.writeString(testPkg.resolve("BetaTest.java"), """
                package com.example;

                import org.junit.Test;

                public class BetaTest {
                    @Test
                    public void smokeCheck() {
                        // intentionally no assert* calls
                    }
                }
                """);

        TestBaselineAnalyzer.TestBaselineResult result = analyzer.analyze(tempRepo);

        assertEquals(3, result.totalTestCount());
        assertEquals(3, result.assertionsPerTestFile().get("src/test/java/com/example/AlphaTest.java"));
        assertEquals(0, result.assertionsPerTestFile().get("src/test/java/com/example/BetaTest.java"));
    }

    @Test
    void returnsZeroCountsWhenNoTestDirectoryExists(@TempDir Path tempRepo) {
        TestBaselineAnalyzer.TestBaselineResult result = analyzer.analyze(tempRepo);

        assertEquals(0, result.totalTestCount());
        assertTrue(result.assertionsPerTestFile().isEmpty());
    }

    @Test
    void countsMockMvcAndExpectAssertionsInSecurityBenchmarkRepo() {
        Path securityRepo = Path.of("benchmark-repos/legacy-security-portal");
        if (!Files.isDirectory(securityRepo)) {
            securityRepo = Path.of("../benchmark-repos/legacy-security-portal");
        }

        TestBaselineAnalyzer.TestBaselineResult result = analyzer.analyze(securityRepo);

        assertEquals(7, result.totalTestCount());
        assertEquals(12, result.assertionsPerTestFile().get("src/test/java/com/legacy/security/PortalSecurityTest.java"));
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos/legacy-employee-crud");
    }
}
