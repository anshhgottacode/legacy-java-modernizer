package com.modernizer.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Local operator acceptance only. Never mounts a repository, touches Azure or uses credentials. */
@EnabledIfSystemProperty(named = "modernizer.live.isolation", matches = "true")
class ExternalIsolationLiveTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TAG = System.getProperty("modernizer.external.image", "maven:3.9-eclipse-temurin-21");

    @Test void liveDockerPolicyAndNonRootNetworklessProbe() throws Exception {
        String image = docker(List.of("docker", "image", "inspect", "--format", "{{.Id}}", TAG), 20).trim();
        UUID job = UUID.randomUUID();
        String name = ExternalWorkerPolicy.name(job);
        try {
            docker(ExternalWorkerPolicy.createProbe(job, image, false), 30);
            JsonNode inspection = JSON.readTree(docker(List.of("docker", "inspect", name), 20)).get(0);
            JsonNode host = inspection.path("HostConfig");
            assertEquals("none", host.path("NetworkMode").asText());
            assertTrue(host.path("ReadonlyRootfs").asBoolean());
            assertFalse(host.path("Privileged").asBoolean());
            assertEquals(ExternalWorkerPolicy.MEMORY_BYTES, host.path("Memory").asLong());
            assertEquals(ExternalWorkerPolicy.MEMORY_BYTES, host.path("MemorySwap").asLong());
            assertEquals(2_000_000_000L, host.path("NanoCpus").asLong());
            assertEquals(ExternalWorkerPolicy.PROCESS_LIMIT, host.path("PidsLimit").asInt());
            assertEquals("10001:10001", inspection.path("Config").path("User").asText());
            assertEquals(image, inspection.path("Image").asText());
            assertEquals("ALL", host.path("CapDrop").get(0).asText());
            assertTrue(host.path("Binds").isNull() || host.path("Binds").isEmpty());
            for (JsonNode mount : inspection.path("Mounts"))
                assertEquals("tmpfs", mount.path("Type").asText(), "No host or shared volumes");
            assertTrue(host.path("Tmpfs").has("/work"));
            String output = docker(List.of("docker", "start", "-a", name), 30);
            assertTrue(output.lines().anyMatch("ISOLATION_PROBE_OK"::equals), output);
            assertEquals("0", docker(List.of("docker", "inspect", "--format", "{{.State.ExitCode}}", name), 20).trim());
        } finally {
            removeAndVerify(name);
        }
    }

    @Test void timeoutRemovesExactDisposableContainer() throws Exception {
        String image = docker(List.of("docker", "image", "inspect", "--format", "{{.Id}}", TAG), 20).trim();
        UUID job = UUID.randomUUID();
        String name = ExternalWorkerPolicy.name(job);
        try {
            docker(ExternalWorkerPolicy.createProbe(job, image, true), 30);
            assertThrows(TimeoutException.class, () -> docker(List.of("docker", "start", "-a", name), 2));
        } finally {
            removeAndVerify(name);
        }
    }

    static void removeAndVerify(String name) throws Exception {
        docker(List.of("docker", "rm", "-f", "-v", name), 20);
        String remaining = docker(List.of("docker", "ps", "-a", "--filter", "name=^/" + name + "$", "--format", "{{.Names}}"), 20);
        assertTrue(remaining.isBlank(), "Isolation probe container was not removed");
    }

    static String docker(List<String> command, int timeoutSeconds) throws Exception {
        return docker(command, timeoutSeconds, null);
    }

    static String docker(List<String> command, int timeoutSeconds, java.nio.file.Path inputFile) throws Exception {
        var builder = new ProcessBuilder(command).redirectErrorStream(true);
        if (inputFile != null) builder.redirectInput(inputFile.toFile());
        Process process = builder.start();
        if (inputFile == null) process.getOutputStream().close();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var output = executor.submit(() -> {
                try (InputStream input = process.getInputStream()) {
                    byte[] data = input.readNBytes(2 * 1024 * 1024 + 1);
                    if (data.length > 2 * 1024 * 1024) throw new IOException("Docker probe output exceeded limit");
                    return new String(data, StandardCharsets.UTF_8);
                }
            });
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new TimeoutException("Docker probe command timed out");
            }
            String result = output.get(5, TimeUnit.SECONDS);
            if (process.exitValue() != 0) throw new IOException("Docker probe command failed: " + result);
            return result;
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
