package com.modernizer.sandbox;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.PullImageResultCallback;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.okhttp.OkDockerHttpClient;
import com.github.dockerjava.transport.DockerHttpClient;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Configures {@code docker-java} over OkHttp and ensures the baseline JDK 8 and JDK 21
 * Maven container images (per ADR-006) are available in the local Docker daemon.
 */
public final class DockerImageManager implements AutoCloseable {

    public static final String JDK_8_IMAGE = "maven:3.9-eclipse-temurin-8";
    public static final String JDK_21_IMAGE = "maven:3.9-eclipse-temurin-21";
    public static final List<String> REQUIRED_IMAGES = List.of(JDK_8_IMAGE, JDK_21_IMAGE);

    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    // Must exceed DockerTestRunner.DEFAULT_TIMEOUT (10 min) so long-lived waitContainer streams do not time out prematurely in OkHttp.
    private static final int READ_TIMEOUT_MILLIS = 660_000;
    private static final long PULL_TIMEOUT_MINUTES = 10;

    private final DockerClient dockerClient;

    public DockerImageManager(DockerClient dockerClient) {
        this.dockerClient = Objects.requireNonNull(dockerClient, "dockerClient must not be null");
    }

    /**
     * Builds a {@link DockerImageManager} backed by {@link OkDockerHttpClient}
     * and the host's default Docker socket / Windows named pipe configuration.
     */
    public static DockerImageManager createDefault() {
        DockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
        DockerHttpClient httpClient = new OkDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .connectTimeout(CONNECT_TIMEOUT_MILLIS)
                .readTimeout(READ_TIMEOUT_MILLIS)
                .build();
        return new DockerImageManager(DockerClientImpl.getInstance(config, httpClient));
    }

    /**
     * Maps a target Java major version (8 or 21) to its ADR-006 sandbox container image.
     */
    public static String imageForJavaVersion(int javaVersion) {
        return switch (javaVersion) {
            case 8 -> JDK_8_IMAGE;
            case 21 -> JDK_21_IMAGE;
            default -> throw new IllegalArgumentException("Unsupported sandbox Java version: " + javaVersion);
        };
    }

    /**
     * Checks whether the Docker daemon responds to {@code ping}.
     */
    public boolean isDaemonReachable() {
        try {
            dockerClient.pingCmd().exec();
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /**
     * Checks whether {@code imageTag} is already present in the local Docker image store.
     */
    public boolean isImagePresent(String imageTag) {
        Objects.requireNonNull(imageTag, "imageTag must not be null");
        try {
            dockerClient.inspectImageCmd(imageTag).exec();
            return true;
        } catch (NotFoundException ex) {
            return false;
        }
    }

    /**
     * Pulls {@code imageTag} if it is not already present locally.
     *
     * @return {@code true} if a pull was executed, {@code false} if already cached locally
     */
    public boolean ensureImage(String imageTag) {
        Objects.requireNonNull(imageTag, "imageTag must not be null");
        if (isImagePresent(imageTag)) {
            return false;
        }
        try {
            boolean completed = dockerClient.pullImageCmd(imageTag)
                    .exec(new PullImageResultCallback())
                    .awaitCompletion(PULL_TIMEOUT_MINUTES, TimeUnit.MINUTES);
            if (!completed) {
                throw new IllegalStateException("Timed out pulling Docker image: " + imageTag);
            }
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while pulling Docker image: " + imageTag, ex);
        }
    }

    /**
     * Ensures both JDK 8 and JDK 21 sandbox images are present locally.
     */
    public void ensureRequiredImages() {
        for (String image : REQUIRED_IMAGES) {
            ensureImage(image);
        }
    }

    public DockerClient dockerClient() {
        return dockerClient;
    }

    @Override
    public void close() throws IOException {
        dockerClient.close();
    }
}
