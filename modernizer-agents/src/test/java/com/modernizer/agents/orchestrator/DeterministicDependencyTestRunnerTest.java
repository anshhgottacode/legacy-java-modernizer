package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DeterministicDependencyTestRunnerTest {
    private static final TestRunResult JAXB_FAILURE = failure("package jakarta.xml.bind.annotation does not exist");
    private static final TestRunResult PASS = new TestRunResult(true, true, 41, 0, 10, List.of(), List.of());
    private static TestRunResult failure(String message) {
        return new TestRunResult(false, false, 0, 0, 10,
                List.of(new CompilerError("App.java", 1, 1, message)), List.of());
    }

    @Test void injectsExistingJaxbFixAndRetestsExactlyOnce(@TempDir Path repo) throws Exception {
        Files.writeString(repo.resolve("pom.xml"), "<project>\n</project>\n");
        var calls = new AtomicInteger();
        var commits = new AtomicInteger();
        var runner = new DeterministicDependencyTestRunner(
                (path, java) -> calls.incrementAndGet() == 1 ? JAXB_FAILURE : PASS,
                path -> commits.incrementAndGet());
        assertEquals(PASS, runner.runTests(repo, 21));
        assertEquals(2, calls.get());
        assertEquals(1, commits.get());
        String pom = Files.readString(repo.resolve("pom.xml"));
        assertTrue(pom.contains("jakarta.xml.bind-api"));
        assertTrue(pom.contains("jaxb-runtime"));
    }

    @Test void leavesBaselineAndUnrelatedFailuresUnchanged(@TempDir Path repo) throws Exception {
        Path pom = repo.resolve("pom.xml");
        String initial = "<project>\n</project>\n";
        Files.writeString(pom, initial);
        var calls = new AtomicInteger();
        var runner = new DeterministicDependencyTestRunner(
                (path, java) -> { calls.incrementAndGet(); return java == 8 ? JAXB_FAILURE : failure("unknown class"); },
                path -> fail("No changes should be committed"));
        assertEquals(JAXB_FAILURE, runner.runTests(repo, 8));
        assertFalse(runner.runTests(repo, 21).compiled());
        assertEquals(2, calls.get());
        assertEquals(initial, Files.readString(pom));
    }

    @Test void retainsFailureAfterOneRemediationWithoutLooping(@TempDir Path repo) throws Exception {
        Files.writeString(repo.resolve("pom.xml"), "<project>\n</project>\n");
        var calls = new AtomicInteger();
        var runner = new DeterministicDependencyTestRunner(
                (path, java) -> { calls.incrementAndGet(); return JAXB_FAILURE; }, path -> {});
        assertEquals(JAXB_FAILURE, runner.runTests(repo, 21));
        assertEquals(2, calls.get());
    }
}
