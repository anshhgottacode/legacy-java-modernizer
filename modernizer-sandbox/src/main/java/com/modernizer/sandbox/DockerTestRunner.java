package com.modernizer.sandbox;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.WaitContainerResultCallback;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.AccessMode;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.Volume;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Isolated {@link TestRunner} executing Maven builds inside JDK 8 or JDK 21 Docker containers
 * with bind-mounted repository and local {@code ~/.m2/repository} cache volumes.
 */
public final class DockerTestRunner implements TestRunner, AutoCloseable {

    static final String CONTAINER_WORKSPACE = "/workspace";
    static final String CONTAINER_M2_REPO = "/root/.m2/repository";
    static final String NON_ROOT_M2_REPO = "/maven-cache";
    static final List<String> NON_ROOT_ENV = List.of("HOME=/tmp", "MAVEN_CONFIG=/tmp/.m2",
            "JAVA_TOOL_OPTIONS=-Duser.home=/tmp");
    static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);
    private static final String SKIP_JAVAFORMAT_FLAG = "-Dspring-javaformat.skip=true";
    private static final long LOG_FLUSH_TIMEOUT_SECONDS = 10;

    private final DockerImageManager imageManager;
    private final Path mavenLocalRepo;
    private final Duration containerTimeout;
    private final CompilerErrorLogParser compilerErrorParser;
    private final SurefireReportParser surefireReportParser;

    public DockerTestRunner(DockerImageManager imageManager) {
        this(
                imageManager,
                defaultMavenLocalRepo(),
                DEFAULT_TIMEOUT,
                new CompilerErrorLogParser(),
                new SurefireReportParser()
        );
    }

    DockerTestRunner(
            DockerImageManager imageManager,
            Path mavenLocalRepo,
            Duration containerTimeout,
            CompilerErrorLogParser compilerErrorParser,
            SurefireReportParser surefireReportParser
    ) {
        this.imageManager = Objects.requireNonNull(imageManager, "imageManager must not be null");
        this.mavenLocalRepo = Objects.requireNonNull(mavenLocalRepo, "mavenLocalRepo must not be null");
        this.containerTimeout = Objects.requireNonNull(containerTimeout, "containerTimeout must not be null");
        if (containerTimeout.isNegative() || containerTimeout.isZero()) {
            throw new IllegalArgumentException("containerTimeout must be positive");
        }
        this.compilerErrorParser = Objects.requireNonNull(compilerErrorParser, "compilerErrorParser must not be null");
        this.surefireReportParser = Objects.requireNonNull(surefireReportParser, "surefireReportParser must not be null");
    }

    /**
     * Creates a {@link DockerTestRunner} wired to the host's default Docker daemon and {@code ~/.m2/repository}.
     */
    public static DockerTestRunner createDefault() {
        return new DockerTestRunner(DockerImageManager.createDefault());
    }

    @Override
    public TestRunResult runTests(Path repoPath, int javaVersion) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Path normalizedRepo = repoPath.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRepo)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + normalizedRepo);
        }
        if (!Files.isRegularFile(normalizedRepo.resolve("pom.xml"))) {
            throw new IllegalArgumentException("No pom.xml found in repository: " + normalizedRepo);
        }

        String imageTag = DockerImageManager.imageForJavaVersion(javaVersion);
        imageManager.ensureImage(imageTag);
        surefireReportParser.clearPreviousReports(normalizedRepo);

        String user = linuxWorkspaceUser(normalizedRepo);
        HostConfig hostConfig = buildHostConfig(normalizedRepo, user);
        List<String> command = buildMavenCommand(normalizedRepo, user);

        long startNanos = System.nanoTime();
        String containerId = null;
        DockerClient dockerClient = imageManager.dockerClient();

        try {
            CreateContainerCmd create = dockerClient.createContainerCmd(imageTag)
                    .withWorkingDir(CONTAINER_WORKSPACE)
                    .withCmd(command)
                    .withHostConfig(hostConfig);
            if (user != null) {
                create.withUser(user).withEnv(NON_ROOT_ENV);
            }
            CreateContainerResponse created = create.exec();
            containerId = created.getId();

            dockerClient.startContainerCmd(containerId).exec();

            StringBuilder logBuffer = new StringBuilder();
            ResultCallback.Adapter<Frame> logCallback = startLogCapture(dockerClient, containerId, logBuffer);

            Integer statusCode = dockerClient.waitContainerCmd(containerId)
                    .exec(new WaitContainerResultCallback())
                    .awaitStatusCode(containerTimeout.toMillis(), TimeUnit.MILLISECONDS);
            int exitCode = statusCode == null ? -1 : statusCode;

            logCallback.awaitCompletion(LOG_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            return buildResult(normalizedRepo, exitCode, logBuffer.toString(), durationMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running Maven tests in Docker", ex);
        } finally {
            removeContainerQuietly(dockerClient, containerId);
        }
    }

    // Linux bind mounts preserve numeric ownership. Never let root-owned test outputs/cache
    // prevent the host service account from running OpenRewrite or cleaning its workspace.
    static String linuxWorkspaceUser(Path workspace) {
        if (!System.getProperty("os.name", "").equalsIgnoreCase("Linux")) return null;
        try {
            int uid = (Integer) Files.getAttribute(workspace, "unix:uid");
            int gid = (Integer) Files.getAttribute(workspace, "unix:gid");
            return uid == 0 ? null : uid + ":" + gid;
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot determine Linux workspace owner", ex);
        }
    }

    HostConfig buildHostConfig(Path normalizedRepo, String user) {
        List<Bind> binds = new ArrayList<>();
        binds.add(new Bind(normalizedRepo.toString(), new Volume(CONTAINER_WORKSPACE), AccessMode.rw));
        if (Files.isDirectory(mavenLocalRepo)) {
            binds.add(new Bind(mavenLocalRepo.toAbsolutePath().normalize().toString(),
                    new Volume(user == null ? CONTAINER_M2_REPO : NON_ROOT_M2_REPO), AccessMode.rw));
        }
        return HostConfig.newHostConfig().withBinds(binds);
    }

    List<String> buildMavenCommand(Path normalizedRepo, String user) {
        String cacheFlag = user != null && Files.isDirectory(mavenLocalRepo)
                ? " -Dmaven.repo.local=" + NON_ROOT_M2_REPO : "";
        Path mvnw = normalizedRepo.resolve("mvnw");
        if (Files.isRegularFile(mvnw) && !containsCarriageReturn(mvnw)) {
            return List.of("sh", "-c", "chmod +x mvnw && ./mvnw test -B " + SKIP_JAVAFORMAT_FLAG + cacheFlag);
        }
        return cacheFlag.isEmpty() ? List.of("mvn", "test", "-B", SKIP_JAVAFORMAT_FLAG)
                : List.of("mvn", "test", "-B", SKIP_JAVAFORMAT_FLAG, cacheFlag.strip());
    }

    private static boolean containsCarriageReturn(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            for (byte b : bytes) {
                if (b == '\r') {
                    return true;
                }
            }
            return false;
        } catch (IOException ex) {
            return true;
        }
    }

    TestRunResult buildResult(Path normalizedRepo, int exitCode, String mavenLog, long durationMs) {
        List<CompilerError> compilerErrors = compilerErrorParser.parse(mavenLog, normalizedRepo);
        boolean compiled = compilerErrorParser.didCompile(exitCode, mavenLog, compilerErrors);
        if (!compiled) {
            return new TestRunResult(false, false, 0, 0, durationMs, compilerErrors, List.of());
        }

        SurefireReportParser.SurefireSummary summary = surefireReportParser.parse(normalizedRepo);
        boolean testsPassed = exitCode == 0 && summary.failedTests() == 0;
        List<TestFailure> failures = summary.testFailures();
        return new TestRunResult(
                true,
                testsPassed,
                summary.totalTests(),
                summary.failedTests(),
                durationMs,
                compilerErrors,
                failures
        );
    }

    private static ResultCallback.Adapter<Frame> startLogCapture(
            DockerClient dockerClient,
            String containerId,
            StringBuilder logBuffer
    ) {
        ResultCallback.Adapter<Frame> callback = new ResultCallback.Adapter<>() {
            @Override
            public void onNext(Frame frame) {
                if (frame != null && frame.getPayload() != null) {
                    synchronized (logBuffer) {
                        logBuffer.append(new String(frame.getPayload(), StandardCharsets.UTF_8));
                    }
                }
            }
        };
        dockerClient.logContainerCmd(containerId)
                .withStdOut(true)
                .withStdErr(true)
                .withFollowStream(true)
                .exec(callback);
        return callback;
    }

    private static void removeContainerQuietly(DockerClient dockerClient, String containerId) {
        if (containerId == null) {
            return;
        }
        try {
            dockerClient.removeContainerCmd(containerId).withForce(true).exec();
        } catch (NotFoundException ignored) {
            // Container already removed.
        } catch (RuntimeException ignored) {
            // Best-effort cleanup; do not mask primary build failure.
        }
    }

    private static Path defaultMavenLocalRepo() {
        return Path.of(System.getProperty("user.home"), ".m2", "repository");
    }

    @Override
    public void close() throws IOException {
        imageManager.close();
    }
}
