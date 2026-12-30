package com.modernizer.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Trusted launcher. Docker commands are fixed and no repository is executed on the host. */
final class ExternalWorker {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final String image;
    ExternalWorker(String image) { this.image = image; }
    boolean configured() { return image != null && image.matches("sha256:[0-9a-f]{64}"); }

    void checkReady() throws IOException, InterruptedException {
        if (!configured()) throw new IOException("External worker is not configured");
        String override = System.getenv("DOCKER_HOST");
        String endpoint = override == null || override.isBlank()
                ? command("docker","context","inspect","--format","{{.Endpoints.docker.Host}}").trim() : override;
        if (!endpoint.matches("(?i)(npipe:/{2,4}\\./pipe/[a-z0-9_.-]+|unix:///[^\\r\\n]+)"))
            throw new IOException("Worker requires a local Docker endpoint");
        if (!image.equals(command("docker","image","inspect","--format","{{.Id}}",image).trim()))
            throw new IOException("Worker image mismatch");
        if (!command("docker","ps","-a","--filter","label="+ExternalWorkerPolicy.LABEL,"--format","{{.Names}}").isBlank())
            throw new IOException("Existing external worker requires operator inspection");
    }

    /** The acquired source stays data-only. All temporary files are removed even on failure. */
    int run(MigrationJobs.Request request, UUID id, Path jobPath, long timeoutMinutes, Consumer<String> logs)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(timeoutMinutes);
        Path tmp = Files.createTempDirectory(jobPath, "transfer-");
        String name = ExternalWorkerPolicy.name(id);
        boolean attemptedCreate = false;
        Process attachment = null;
        ExecutorService streams = Executors.newVirtualThreadPerTaskExecutor();
        try (var source = new ExternalRepositoryAcquirer().acquire(request, tmp)) {
            Path input = tmp.resolve("input.zip"), output = tmp.resolve("output.zip");
            ExternalArtifacts.packageInput(source.directory(),input);
            logs.accept("Pinned GitHub source verified. Creating disposable offline worker.");
            attemptedCreate = true;
            command(ExternalWorkerPolicy.createArtifactWorker(id,image).toArray(String[]::new));
            verify(JSON.readTree(command("docker","inspect",name)).get(0), image);
            attachment = new ProcessBuilder("docker","start","-a","-i",name)
                    .redirectInput(input.toFile()).start();
            Process child = attachment;
            Future<?> binary = streams.submit(() -> {
                try (InputStream in = child.getInputStream(); OutputStream out = Files.newOutputStream(output)) {
                    byte[] buffer = new byte[8192]; long total = 0;
                    for (int n; (n=in.read(buffer))!=-1;) {
                        if ((total += n) > ExternalArtifacts.MAX_WIRE) throw new IOException("Worker output limit");
                        out.write(buffer,0,n);
                    }
                } catch (IOException ex) { child.destroyForcibly(); throw new UncheckedIOException(ex); }
            });
            Future<?> text = streams.submit(() -> {
                try (InputStream in = child.getErrorStream()) {
                    byte[] buffer = new byte[4096]; StringBuilder line = new StringBuilder(); long total=0;
                    for (int n; (n=in.read(buffer))!=-1;) {
                        if ((total+=n)>8L*1024*1024) throw new IOException("Worker log limit");
                        for (int i=0;i<n;i++) {
                            int b=buffer[i]&255;
                            if (b==10) { logs.accept(line.toString()); line.setLength(0); }
                            else if (line.length()<2000 && b>=32 && b!=127) line.append((char)b);
                        }
                    }
                    if (!line.isEmpty()) logs.accept(line.toString());
                } catch (IOException ex) { child.destroyForcibly(); throw new UncheckedIOException(ex); }
            });
            if (!attachment.waitFor(Math.max(1, deadline-System.nanoTime()),TimeUnit.NANOSECONDS))
                throw new TimeoutException("External worker timed out");
            binary.get(5,TimeUnit.SECONDS); text.get(5,TimeUnit.SECONDS);
            int exit = Integer.parseInt(command("docker","inspect","--format","{{.State.ExitCode}}",name).trim());
            if (exit != attachment.exitValue()) throw new IOException("Worker exit mismatch");
            ExternalArtifacts.receive(output,source.directory(),jobPath);
            return exit;
        } finally {
            if (attachment != null && attachment.isAlive()) attachment.destroyForcibly();
            streams.shutdownNow();
            boolean interrupted = Thread.interrupted();
            try {
                if (attemptedCreate) cleanup(name);
            } catch (Exception ex) { throw new CleanupFailure(ex); }
            finally {
                try { ExternalArtifacts.deleteTree(tmp); }
                finally { if (interrupted) Thread.currentThread().interrupt(); }
            }
        }
    }

    static void verify(JsonNode inspection, String image) throws IOException {
        var host=inspection.path("HostConfig"); var config=inspection.path("Config");
        if (!image.equals(inspection.path("Image").asText()) || !"none".equals(host.path("NetworkMode").asText())
                || !host.path("ReadonlyRootfs").asBoolean() || host.path("Privileged").asBoolean()
                || !host.path("Binds").isEmpty() || !host.path("Devices").isEmpty()
                || !"10001:10001".equals(config.path("User").asText())
                || !"/opt/modernizer/run-artifacts.sh".equals(config.path("Entrypoint").path(0).asText())
                || host.path("Memory").asLong()!=ExternalWorkerPolicy.MEMORY_BYTES
                || host.path("MemorySwap").asLong()!=ExternalWorkerPolicy.MEMORY_BYTES
                || host.path("NanoCpus").asLong()!=2_000_000_000L
                || host.path("PidsLimit").asInt()!=ExternalWorkerPolicy.PROCESS_LIMIT
                || !host.path("CapDrop").toString().contains("\"ALL\"")
                || !host.path("SecurityOpt").toString().contains("no-new-privileges")
                || !host.path("Tmpfs").path("/work").asText().contains("size=1900m")
                || !host.path("Tmpfs").path("/tmp").asText().contains("size=64m")
                || "host".equals(host.path("PidMode").asText()) || "host".equals(host.path("IpcMode").asText()))
            throw new IOException("Worker isolation inspection failed");
        for (JsonNode mount : inspection.path("Mounts"))
            if (!"tmpfs".equals(mount.path("Type").asText())) throw new IOException("Unexpected worker mount");
        for (JsonNode env : config.path("Env"))
            if (env.asText().matches("(?i)(.*TOKEN|.*PASSWORD|.*SECRET|.*PROXY|.*CREDENTIAL|AWS_.*|AZURE_.*|SSH_.*|MODERNIZER_SEED)=.*"))
                throw new IOException("Unexpected credential or proxy environment");
    }

    private static void cleanup(String name) throws Exception {
        try { command("docker","rm","-f","-v",name); }
        catch (IOException ignored) { /* Verify absence, including a failed create. */ }
        if (!command("docker","ps","-a","--filter","name=^/"+name+"$","--format","{{.Names}}").isBlank())
            throw new IOException("Worker removal not verified");
    }

    static final class CleanupFailure extends IOException {
        CleanupFailure(Throwable cause) { super("Worker removal not verified",cause); }
    }

    private static String command(String... args) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        var ex = Executors.newVirtualThreadPerTaskExecutor();
        try {
            p.getOutputStream().close();
            var future=ex.submit(() -> {
                try (var in=p.getInputStream()) {
                    byte[] bytes=in.readNBytes(1024*1024+1);
                    if (bytes.length>1024*1024) throw new IOException("Docker control output limit");
                    return new String(bytes,StandardCharsets.UTF_8);
                }
            });
            if (!p.waitFor(20,TimeUnit.SECONDS)) throw new IOException("Docker control timeout");
            String result;
            try { result=future.get(3,TimeUnit.SECONDS); }
            catch (ExecutionException|TimeoutException e) { throw new IOException("Docker control read failed",e); }
            if (p.exitValue()!=0) throw new IOException("Docker control command failed");
            return result;
        } finally {
            if (p.isAlive()) p.destroyForcibly();
            ex.shutdownNow();
        }
    }
}
