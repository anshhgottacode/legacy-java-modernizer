package com.modernizer.sandbox;

import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Only selected by the disposable Linux worker's trusted entrypoint. All Maven processes run
 * inside that same outer container; no nested Docker, host mounts or host Maven cache.
 */
public final class IsolatedWorkerTestRunner implements TestRunner, AutoCloseable {
    private final CompilerErrorLogParser compiler = new CompilerErrorLogParser();
    private final SurefireReportParser surefire = new SurefireReportParser();

    @Override public TestRunResult runTests(Path repoPath, int javaVersion) {
        Path repo = repoPath.toAbsolutePath().normalize();
        if (!repo.startsWith(Path.of("/work")) || !Files.isRegularFile(repo.resolve("pom.xml"))
                || (javaVersion != 8 && javaVersion != 21))
            throw new IllegalArgumentException("Invalid isolated worker build target");
        if (!Files.isExecutable(Path.of("/opt/modernizer/mvn-safe")))
            throw new IllegalStateException("Isolated worker Maven executable missing");
        long started = System.nanoTime();
        Process process = null;
        Path log = null;
        try {
            surefire.clearPreviousReports(repo);
            log = Files.createTempFile(Path.of("/work"), "maven-", ".log");
            var builder = new ProcessBuilder("/opt/modernizer/mvn-safe", "test", "-B",
                    "-Dspring-javaformat.skip=true").directory(repo.toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("JAVA_HOME", javaVersion == 8 ? "/opt/java8" : "/opt/java/openjdk");
            process = builder.start();
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                throw new IllegalStateException("Isolated Maven test timed out");
            }
            String output;
            try (var input = Files.newInputStream(log)) {
                byte[] bytes = input.readNBytes(8 * 1024 * 1024 + 1);
                if (bytes.length > 8 * 1024 * 1024) throw new IOException("Maven log exceeds limit");
                output = new String(bytes, StandardCharsets.UTF_8);
            }
            if (process.exitValue() != 0) {
                String tail = output.substring(Math.max(0, output.length() - 12000))
                        .replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", "?");
                System.err.println("Isolated Maven failure (JDK " + javaVersion + "):\n" + tail);
            }
            var errors = compiler.parse(output, repo);
            boolean compiled = compiler.didCompile(process.exitValue(), output, errors);
            var summary = compiled ? surefire.parse(repo) : SurefireReportParser.SurefireSummary.empty();
            return new TestRunResult(compiled, compiled && process.exitValue() == 0 && summary.failedTests() == 0,
                    summary.totalTests(), summary.failedTests(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                    errors, compiled ? summary.testFailures() : List.of());
        } catch (IOException ex) {
            throw new IllegalStateException("Isolated Maven test failed", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Isolated Maven test interrupted", ex);
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            if (log != null) try { Files.deleteIfExists(log); } catch (IOException ignored) {}
        }
    }

    @Override public void close() { }
}
