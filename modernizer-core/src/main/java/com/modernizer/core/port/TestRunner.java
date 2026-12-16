package com.modernizer.core.port;

import com.modernizer.core.model.TestRunResult;

import java.nio.file.Path;

/**
 * Isolated build-and-test contract implemented by Partner A ({@code modernizer-sandbox})
 * and mocked in {@code modernizer-core} for independent agent development.
 */
public interface TestRunner {

    TestRunResult runTests(Path repoPath, int javaVersion);
}
