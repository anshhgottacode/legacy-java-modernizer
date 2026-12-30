package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One deterministic dependency remediation before returning the target build result.
 * Used only for the isolated OpenRewrite worker, never the benchmark ablations.
 */
public final class DeterministicDependencyTestRunner implements TestRunner {
    private static final System.Logger LOG = System.getLogger(DeterministicDependencyTestRunner.class.getName());
    private final TestRunner delegate;
    private final Consumer<Path> checkpoint;

    public DeterministicDependencyTestRunner(TestRunner delegate, Consumer<Path> checkpoint) {
        this.delegate = Objects.requireNonNull(delegate);
        this.checkpoint = Objects.requireNonNull(checkpoint);
    }

    @Override
    public TestRunResult runTests(Path repo, int javaVersion) {
        TestRunResult result = delegate.runTests(repo, javaVersion);
        if (javaVersion != 21 || result.compiled()) return result;

        List<String> added = PomDependencyInjector.injectMissingDependencies(repo, result);
        if (added.isEmpty()) return result;

        LOG.log(System.Logger.Level.INFO, "Deterministic dependency remediation: {0}; retesting once", added);
        checkpoint.accept(repo);
        return delegate.runTests(repo, javaVersion);
    }
}
