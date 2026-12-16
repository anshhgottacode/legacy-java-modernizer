package com.modernizer.core.mock;

import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.IssueCategory;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockContractsTest {

    @Test
    void mockCodeScannerReturnsLegacyEmployeeManifest() {
        CodeScanner scanner = new MockCodeScanner();

        MigrationManifest manifest = scanner.scan(Path.of("benchmark-repos/legacy-employee-crud"));

        assertEquals("1.8", manifest.currentJavaVersion());
        assertEquals("2.7.18", manifest.currentSpringBootVersion());
        assertEquals(5, manifest.baselineTestCount());
        assertEquals(4, manifest.issues().size());
        assertTrue(manifest.issues().stream().anyMatch(i -> i.category() == IssueCategory.SPRING_SECURITY_5));
        assertEquals(8, manifest.assertionsPerTestFile().get("src/test/java/com/legacy/employee/EmployeeControllerTest.java"));
    }

    @Test
    void mockTestRunnerReturnsDefaultPassingAndCustomFailureResults() {
        TestRunner passingRunner = new MockTestRunner();
        TestRunResult pass = passingRunner.runTests(Path.of("repo"), 8);

        assertTrue(pass.compiled());
        assertTrue(pass.testsPassed());
        assertEquals(5, pass.totalTests());
        assertEquals(0, pass.failedTests());

        TestRunner failingRunner = new MockTestRunner(new TestRunResult(
                false,
                false,
                0,
                0,
                900L,
                List.of(new CompilerError("SecurityConfig.java", 8, 72, "cannot find symbol")),
                List.of()
        ));
        TestRunResult fail = failingRunner.runTests(Path.of("repo"), 21);

        assertFalse(fail.compiled());
        assertFalse(fail.testsPassed());
        assertEquals(1, fail.compilerErrors().size());
    }
}
