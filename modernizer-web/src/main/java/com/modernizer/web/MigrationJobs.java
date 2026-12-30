package com.modernizer.web;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.logging.Logger;

@Service
public class MigrationJobs {
    static final Set<String> REPOS = Set.of("spring-petclinic", "legacy-employee-crud", "legacy-security-portal", "legacy-jdk8-apis");
    static final Set<String> MODES = Set.of("hybrid", "openrewrite-only", "llm-only");
    private static final Pattern STAGE = Pattern.compile("Stage (SCAN|BASELINE_TEST|PLAN|DETERMINISTIC_REFACTOR|TEST_LOOP|REVIEW|PR)\\b");
    private static final int MAX_LOGS = 400;
    static final int MAX_JOBS = 12;
    private static final Logger LOG = Logger.getLogger(MigrationJobs.class.getName());
    private final Path root, directory, jar;
    private final long timeoutMinutes;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean requiresInspection;
    private final Map<UUID, Job> jobs = new LinkedHashMap<>();

    public MigrationJobs(@Value("${modernizer.root}") String root,
                         @Value("${modernizer.jobs}") String directory,
                         @Value("${modernizer.timeout-minutes}") long timeoutMinutes) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.jar = this.root.resolve("modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar");
        this.timeoutMinutes = Math.max(1, Math.min(90, timeoutMinutes));
    }

    public boolean ready() {
        return !requiresInspection && Files.isRegularFile(jar) && Files.isDirectory(root.resolve("benchmark-repos"));
    }

    public record Request(String repository, String mode, int maxRetries) {}
    public record Snapshot(UUID id, String repository, String mode, String status, String stage,
                           Instant startedAt, Instant finishedAt, List<String> logs, boolean reportAvailable) {}

    static boolean valid(Request r) {
        return r != null && r.repository() != null && r.mode() != null
                && REPOS.contains(r.repository()) && MODES.contains(r.mode())
                && r.maxRetries() >= 0 && r.maxRetries() <= 3;
    }

    public synchronized Snapshot start(Request request) throws IOException {
        if (!valid(request)) throw new IllegalArgumentException("Choose a bundled repository, mode and 0–3 retries.");
        if (!ready()) throw new IllegalStateException("CLI not built.");
        if (jobs.values().stream().anyMatch(Job::active)) throw new RejectedExecutionException("A migration is already running.");
        while (jobs.size() >= MAX_JOBS) {
            Job oldest = jobs.values().iterator().next();
            deleteTree(oldest.path);
            jobs.remove(oldest.id);
        }
        Files.createDirectories(directory);
        UUID id = UUID.randomUUID();
        Path jobPath = Files.createDirectory(directory.resolve(id.toString()));
        Files.createDirectory(jobPath.resolve("tmp"));
        Job job = new Job(id, request, jobPath);
        jobs.put(id, job);
        worker.submit(() -> execute(job));
        return job.snapshot();
    }

    public synchronized Optional<Snapshot> get(UUID id) {
        return Optional.ofNullable(jobs.get(id)).map(Job::snapshot);
    }

    public synchronized Optional<Path> report(UUID id) {
        Job job = jobs.get(id);
        return job == null || job.active() ? Optional.empty() : Optional.of(job.path.resolve("migration-report.html")).filter(Files::isRegularFile);
    }

    private void execute(Job job) {
        Process process = null;
        Thread reader = null;
        try {
            Path source = root.resolve("benchmark-repos").resolve(job.request.repository());
            if (!Files.isDirectory(source)) throw new IOException("Benchmark missing");
            job.status = "RUNNING";
            job.append("Launching the original Modernizer CLI in a fresh workspace.");
            List<String> command = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Djava.io.tmpdir=" + job.path.resolve("tmp"), "-jar", jar.toString(), "upgrade",
                    "--repo", source.toString(), "--mode", job.request.mode(),
                    "--max-retries", Integer.toString(job.request.maxRetries()));
            ProcessBuilder builder = new ProcessBuilder(command).directory(job.path.toFile()).redirectErrorStream(true);
            // A public benchmark run must never inherit GitHub or unrelated API credentials.
            builder.environment().remove("GITHUB_TOKEN");
            builder.environment().remove("MODERNIZER_TOKEN");
            builder.environment().remove("MODERNIZER_OWNER_TOKEN");
            builder.environment().remove("MODERNIZER_CO_ADMIN_TOKEN");
            process = builder.start();
            job.process = process;
            Process child = process;
            reader = Thread.startVirtualThread(() -> {
                try (BufferedReader stream = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; (line = stream.readLine()) != null;) job.append(line);
                } catch (IOException ignored) { /* Process closed. */ }
            });
            boolean ended = process.waitFor(timeoutMinutes, TimeUnit.MINUTES);
            if (!ended) {
                terminate(process);
                job.append("Run exceeded the configured time limit. Runner disabled until an administrator inspects and restarts it.");
            }
            reader.join(5000);
            if (!ended) { requiresInspection = true; job.status = "TIMED_OUT"; }
            else if (process.exitValue() == 0 && "COMPLETED".equals(job.outcome)) job.status = "COMPLETED";
            else if ("NEEDS_HUMAN_REVIEW".equals(job.outcome)) job.status = "NEEDS_HUMAN_REVIEW";
            else job.status = "FAILED";
        } catch (Exception ex) {
            if (process != null) terminate(process);
            job.append("Runner failed: " + ex.getClass().getSimpleName());
            job.status = "FAILED";
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            job.finishedAt = Instant.now();
            job.process = null;
            LOG.info(() -> "JOB_FINISHED jobId=" + job.id + " status=" + job.status + " finishedAt=" + job.finishedAt);
        }
    }

    private static void terminate(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private static void deleteTree(Path path) throws IOException {
        try (var files = Files.walk(path)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }

    @PreDestroy
    public synchronized void stop() {
        for (Job job : jobs.values()) if (job.process != null) terminate(job.process);
        worker.shutdownNow();
    }

    static final class Job {
        final UUID id;
        final Request request;
        final Path path;
        final Instant startedAt = Instant.now();
        final Deque<String> logs = new ArrayDeque<>();
        volatile Instant finishedAt;
        volatile String status = "QUEUED", stage = "QUEUED", outcome = "";
        volatile Process process;
        Job(UUID id, Request request, Path path) { this.id = id; this.request = request; this.path = path; }
        boolean active() { return "QUEUED".equals(status) || "RUNNING".equals(status); }
        synchronized void append(String line) {
            var matcher = STAGE.matcher(line);
            if (matcher.find()) stage = matcher.group(1);
            if (line.startsWith("Migration state: COMPLETED")) outcome = "COMPLETED";
            if (line.startsWith("Migration state: NEEDS_HUMAN_REVIEW")) outcome = "NEEDS_HUMAN_REVIEW";
            if (logs.size() == MAX_LOGS) logs.removeFirst();
            logs.addLast(line.length() > 2000 ? line.substring(0, 2000) + "…" : line);
        }
        synchronized Snapshot snapshot() {
            return new Snapshot(id, request.repository(), request.mode(), status, stage, startedAt,
                    finishedAt, List.copyOf(logs), !active() && Files.isRegularFile(path.resolve("migration-report.html")));
        }
    }
}
