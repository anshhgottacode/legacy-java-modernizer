package com.modernizer.core.mock;

import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic {@link TestRunner} mock returning a hardcoded {@link TestRunResult}
 * so Partner B can exercise orchestrator flows without waiting for the Docker sandbox.
 */
public class MockTestRunner implements TestRunner {

    private final TestRunResult result;

    public MockTestRunner() {
        this(new TestRunResult(true, true, 5, 0, 1250L, List.of(), List.of()));
    }

    public MockTestRunner(TestRunResult result) {
        this.result = Objects.requireNonNull(result, "result must not be null");
    }

    @Override
    public TestRunResult runTests(Path repoPath, int javaVersion) {
        return result;
    }
}
