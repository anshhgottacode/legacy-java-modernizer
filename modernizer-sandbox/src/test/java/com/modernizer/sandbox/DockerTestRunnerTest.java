package com.modernizer.sandbox;

import com.github.dockerjava.api.model.AccessMode;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.HostConfig;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DockerTestRunnerTest {

    @Test
    void buildsReadWriteWorkspaceAndM2BindsAndSelectsMavenCommand(@TempDir Path tempDir) throws IOException {
        Path repoDir = Files.createDirectory(tempDir.resolve("sample-repo"));
        Path m2Repo = Files.createDirectory(tempDir.resolve("m2-repo"));
        Files.writeString(repoDir.resolve("pom.xml"), "<project/>");

        try (DockerTestRunner runner = new DockerTestRunner(
                DockerImageManager.createDefault(),
                m2Repo,
                Duration.ofMinutes(5),
                new CompilerErrorLogParser(),
                new SurefireReportParser()
        )) {
            HostConfig hostConfig = runner.buildHostConfig(repoDir, null);
            List<Bind> binds = Arrays.asList(hostConfig.getBinds());

            assertEquals(2, binds.size());
            assertTrue(binds.stream().anyMatch(b ->
                    b.getVolume().getPath().equals(DockerTestRunner.CONTAINER_WORKSPACE)
                            && b.getAccessMode() == AccessMode.rw));
            assertTrue(binds.stream().anyMatch(b ->
                    b.getVolume().getPath().equals(DockerTestRunner.CONTAINER_M2_REPO)
                            && b.getAccessMode() == AccessMode.rw));

            assertEquals(List.of("mvn", "test", "-B", "-Dspring-javaformat.skip=true"), runner.buildMavenCommand(repoDir, null));

            Files.writeString(repoDir.resolve("mvnw"), "#!/bin/sh\n");
            assertEquals(
                    List.of("sh", "-c", "chmod +x mvnw && ./mvnw test -B -Dspring-javaformat.skip=true"),
                    runner.buildMavenCommand(repoDir, null)
            );

            // Windows CRLF mvnw breaks Linux shebang execution; fall back to container mvn without mutating repo
            Files.writeString(repoDir.resolve("mvnw"), "#!/bin/sh\r\n");
            assertEquals(List.of("mvn", "test", "-B", "-Dspring-javaformat.skip=true"), runner.buildMavenCommand(repoDir, null));
        }
    }

    @Test
    void mapsLinuxServiceIdentityAndUsesWritableNonRootCache(@TempDir Path tempDir) throws IOException {
        Path repo = Files.createDirectory(tempDir.resolve("repo"));
        Path cache = Files.createDirectory(tempDir.resolve("cache"));
        if (System.getProperty("os.name", "").equalsIgnoreCase("Linux")) {
            int uid = (Integer) Files.getAttribute(repo, "unix:uid");
            int gid = (Integer) Files.getAttribute(repo, "unix:gid");
            assertEquals(uid == 0 ? null : uid + ":" + gid, DockerTestRunner.linuxWorkspaceUser(repo));
        }
        try (DockerTestRunner runner = new DockerTestRunner(DockerImageManager.createDefault(), cache,
                Duration.ofMinutes(5), new CompilerErrorLogParser(), new SurefireReportParser())) {
            List<Bind> binds = Arrays.asList(runner.buildHostConfig(repo, "1234:1234").getBinds());
            assertTrue(binds.stream().anyMatch(b -> b.getVolume().getPath().equals("/maven-cache")));
            assertFalse(binds.stream().anyMatch(b -> b.getVolume().getPath().startsWith("/root/")));
            assertEquals(List.of("mvn", "test", "-B", "-Dspring-javaformat.skip=true",
                    "-Dmaven.repo.local=/maven-cache"), runner.buildMavenCommand(repo, "1234:1234"));
            Files.writeString(repo.resolve("mvnw"), "#!/bin/sh\n");
            assertEquals(List.of("sh", "-c", "chmod +x mvnw && ./mvnw test -B -Dspring-javaformat.skip=true -Dmaven.repo.local=/maven-cache"),
                    runner.buildMavenCommand(repo, "1234:1234"));
            assertTrue(DockerTestRunner.NON_ROOT_ENV.contains("JAVA_TOOL_OPTIONS=-Duser.home=/tmp"));
        }
    }

    @Test
    void mapsBuildLogSurefireXmlAndExitCodeIntoTestRunResult(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        Path reportsDir = Files.createDirectories(tempDir.resolve(SurefireReportParser.SUREFIRE_REPORTS_DIR));
        Files.writeString(reportsDir.resolve("TEST-com.legacy.employee.EmployeeControllerTest.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="com.legacy.employee.EmployeeControllerTest" tests="5" errors="0" skipped="0" failures="1">
                  <testcase name="deleteEmployee" classname="com.legacy.employee.EmployeeControllerTest" time="0.2">
                    <failure message="Expected 204 but got 403" type="AssertionError">AssertionError: Expected 204 but got 403</failure>
                  </testcase>
                </testsuite>
                """);

        try (DockerTestRunner runner = new DockerTestRunner(
                DockerImageManager.createDefault(),
                tempDir,
                Duration.ofMinutes(5),
                new CompilerErrorLogParser(),
                new SurefireReportParser()
        )) {
            String failedCompileLog = """
                    [ERROR] COMPILATION ERROR :
                    [ERROR] /workspace/src/main/java/com/legacy/employee/config/SecurityConfig.java:[8,72] cannot find symbol
                    """;

            // Even if stale Surefire XML exists on disk, compile failure must not report stale test counts
            TestRunResult compileFailure = runner.buildResult(tempDir, 1, failedCompileLog, 850L);
            assertFalse(compileFailure.compiled());
            assertFalse(compileFailure.testsPassed());
            assertEquals(0, compileFailure.totalTests());
            assertTrue(compileFailure.testFailures().isEmpty());
            assertEquals(1, compileFailure.compilerErrors().size());
            assertEquals(850L, compileFailure.buildDurationMs());

            TestRunResult testFailure = runner.buildResult(
                    tempDir,
                    1,
                    "[INFO] --- surefire:3.5.2:test ---\n[ERROR] Tests run: 5, Failures: 1",
                    1100L
            );
            assertTrue(testFailure.compiled());
            assertFalse(testFailure.testsPassed());
            assertEquals(5, testFailure.totalTests());
            assertEquals(1, testFailure.failedTests());
            assertEquals(1, testFailure.testFailures().size());
            assertEquals("deleteEmployee", testFailure.testFailures().get(0).testMethod());

            Files.writeString(reportsDir.resolve("TEST-com.legacy.employee.EmployeeControllerTest.xml"), """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <testsuite name="com.legacy.employee.EmployeeControllerTest" tests="5" errors="0" skipped="0" failures="0"/>
                    """);
            TestRunResult success = runner.buildResult(tempDir, 0, "[INFO] BUILD SUCCESS", 1200L);
            assertTrue(success.compiled());
            assertTrue(success.testsPassed());
            assertEquals(5, success.totalTests());
            assertEquals(0, success.failedTests());
            assertTrue(success.compilerErrors().isEmpty());
            assertTrue(success.testFailures().isEmpty());
        }
    }

    @Test
    void rejectsMissingPomOrUnsupportedJavaVersion(@TempDir Path tempDir) throws IOException {
        try (DockerTestRunner runner = DockerTestRunner.createDefault()) {
            assertThrows(IllegalArgumentException.class, () -> runner.runTests(tempDir, 21));

            Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
            assertThrows(IllegalArgumentException.class, () -> runner.runTests(tempDir, 17));
        }
    }

    @Test
    void runsLegacyBenchmarkTestsInJdk8ContainerWhenDockerIsAvailable(@TempDir Path tempDir) throws IOException {
        try (DockerImageManager imageManager = DockerImageManager.createDefault();
             DockerTestRunner runner = new DockerTestRunner(imageManager)) {
            Assumptions.assumeTrue(
                    imageManager.isDaemonReachable(),
                    "Skipping live DockerTestRunner test: Docker Engine not reachable"
            );

            Path isolatedRepo = tempDir.resolve("legacy-employee-crud");
            copyDirectory(resolveBenchmarkRepo(), isolatedRepo);

            TestRunResult result = runner.runTests(isolatedRepo, 8);

            assertTrue(result.compiled());
            assertTrue(result.testsPassed());
            assertEquals(5, result.totalTests());
            assertEquals(0, result.failedTests());
            assertTrue(result.compilerErrors().isEmpty());
            assertTrue(result.testFailures().isEmpty());
            Path reports = isolatedRepo.resolve("target/surefire-reports");
            assertTrue(Files.isDirectory(reports));
            if (DockerTestRunner.linuxWorkspaceUser(isolatedRepo) != null) {
                assertEquals(Files.getAttribute(isolatedRepo, "unix:uid"), Files.getAttribute(reports, "unix:uid"));
                assertTrue(Files.isWritable(reports));
            }
        }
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
