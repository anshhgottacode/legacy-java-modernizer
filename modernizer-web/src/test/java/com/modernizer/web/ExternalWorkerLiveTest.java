package com.modernizer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.modernizer.web.ExternalIsolationLiveTest.docker;
import static com.modernizer.web.ExternalIsolationLiveTest.removeAndVerify;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Operator-only acceptance of the real worker. No API grant is redeemed and external API
 * execution remains disabled. The approved, verified GitHub tree is streamed as data.
 */
@EnabledIfSystemProperty(named = "modernizer.live.worker", matches = "true")
class ExternalWorkerLiveTest {
    @TempDir Path parent;

    @Test void pinnedPetclinicMigratesInNetworklessWorker() throws Exception {
        String image = System.getProperty("modernizer.external.image");
        String sha = System.getProperty("modernizer.external.sha");
        assertNotNull(image, "Pass the locally built immutable image ID");
        assertTrue(image.matches("sha256:[0-9a-f]{64}"));
        var request = new MigrationJobs.Request(null, "openrewrite-only", 0, "external",
                "https://github.com/spring-projects/spring-petclinic", sha);
        assertTrue(MigrationJobs.valid(request));
        Path zip = parent.resolve("input.zip");
        try (var source = new ExternalRepositoryAcquirer().acquire(request, parent);
             var out = new ZipOutputStream(Files.newOutputStream(zip));
             var paths = Files.walk(source.directory())) {
            for (Path file : paths.filter(p -> !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Unexpected source file");
                String name = source.directory().relativize(file).toString().replace('\\', '/');
                out.putNextEntry(new ZipEntry(name));
                Files.copy(file, out);
                out.closeEntry();
            }
        }
        UUID jobId = UUID.randomUUID();
        String name = ExternalWorkerPolicy.name(jobId);
        try {
            docker(ExternalWorkerPolicy.createWorker(jobId, image), 30);
            var inspected = new ObjectMapper().readTree(docker(List.of("docker", "inspect", name), 20)).get(0);
            var host = inspected.path("HostConfig");
            assertEquals(image, inspected.path("Image").asText());
            assertEquals("none", host.path("NetworkMode").asText());
            assertTrue(host.path("ReadonlyRootfs").asBoolean());
            assertFalse(host.path("Privileged").asBoolean());
            assertEquals("10001:10001", inspected.path("Config").path("User").asText());
            assertEquals(ExternalWorkerPolicy.MEMORY_BYTES, host.path("Memory").asLong());
            assertEquals(ExternalWorkerPolicy.PROCESS_LIMIT, host.path("PidsLimit").asInt());
            assertTrue(host.path("Binds").isNull() || host.path("Binds").isEmpty());
            for (var mount : inspected.path("Mounts")) assertEquals("tmpfs", mount.path("Type").asText());
            for (var env : inspected.path("Config").path("Env"))
                assertFalse(env.asText().matches("(?i)(.*TOKEN|.*PASSWORD|.*SECRET|.*PROXY|MODERNIZER_SEED)=.*"));
            System.out.println("Starting actual offline PetClinic migration in disposable container " + name);
            String output = docker(List.of("docker", "start", "-a", "-i", name), 45 * 60, zip);
            System.out.println(output);
            assertEquals("0", docker(List.of("docker", "inspect", "--format", "{{.State.ExitCode}}", name), 20).trim());
            assertTrue(output.contains("Migration state: COMPLETED"), output);
            assertTrue(output.contains("41/41"), output);
            assertTrue(output.lines().anyMatch("WORKER_REPORT_PRESENT"::equals), output);
        } finally {
            // Fail visibly if forced removal/verification fails.
            removeAndVerify(name);
            Files.deleteIfExists(zip);
        }
    }
}
