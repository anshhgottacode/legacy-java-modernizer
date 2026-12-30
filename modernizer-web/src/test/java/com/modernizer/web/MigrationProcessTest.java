package com.modernizer.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.jar.*;
import static org.junit.jupiter.api.Assertions.*;

class MigrationProcessTest {
    @TempDir Path root;
    @Test void runsARealChildProcessAndReturnsItsReport() throws Exception {
        Files.createDirectories(root.resolve("benchmark-repos/spring-petclinic"));
        Path jar = root.resolve("modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar");
        Files.createDirectories(jar.getParent());
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, CliProcessFixture.class.getName());
        String classFile = CliProcessFixture.class.getName().replace('.', '/') + ".class";
        try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var in = CliProcessFixture.class.getClassLoader().getResourceAsStream(classFile)) {
            out.putNextEntry(new JarEntry(classFile));
            assertNotNull(in);
            in.transferTo(out);
            out.closeEntry();
        }
        MigrationJobs jobs = new MigrationJobs(root.toString(), root.resolve("jobs").toString(), 1);
        try {
            var request = new MigrationJobs.Request("spring-petclinic", "hybrid", 3);
            var first = jobs.start(request);
            assertThrows(RejectedExecutionException.class, () -> jobs.start(request));
            MigrationJobs.Snapshot status = first;
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (status.finishedAt() == null && System.nanoTime() < deadline) {
                Thread.sleep(50);
                status = jobs.get(first.id()).orElseThrow();
            }
            assertEquals("COMPLETED", status.status());
            assertEquals("REVIEW", status.stage());
            assertTrue(status.reportAvailable());
            assertEquals("<html>Fixture only</html>", Files.readString(jobs.report(first.id()).orElseThrow()));
        } finally { jobs.stop(); }
    }
}
