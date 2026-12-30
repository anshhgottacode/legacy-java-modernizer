package com.modernizer.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Operator-side Docker policy. No user-controlled flags, mount paths or image references. */
final class ExternalWorkerPolicy {
    static final String LABEL = "com.modernizer.external-worker";
    static final long MEMORY_BYTES = 3L * 1024 * 1024 * 1024;
    static final int PROCESS_LIMIT = 256;

    private ExternalWorkerPolicy() {}

    static String name(UUID jobId) { return "modernizer-external-" + jobId; }

    /**
     * Used by the isolation acceptance probe. The trusted launcher supplies the local image ID;
     * no guest request may supply this ID, entrypoint, environment or command.
     */
    static List<String> createProbe(UUID id, String imageId, boolean timeoutProbe) {
        var command = base(id, imageId);
        command.addAll(List.of("--entrypoint", "/bin/sh", imageId, "-ec"));
        command.add(timeoutProbe ? "sleep 300" : shellTransport("""
                echo "Checking non-root user and credential isolation"
                test "$(id -u)" = 10001
                test ! -S /var/run/docker.sock
                test ! -S /run/docker.sock
                test -z "${MODERNIZER_OWNER_TOKEN+x}${MODERNIZER_CO_ADMIN_TOKEN+x}${GITHUB_TOKEN+x}"
                echo "Checking network and process privileges"
                test "$(ls -1 /sys/class/net)" = lo
                test -z "$(awk 'NR>1 {print}' /proc/net/route)"
                grep -Eq '^NoNewPrivs:[[:space:]]+1$' /proc/self/status
                grep -Eq '^CapEff:[[:space:]]+0+$' /proc/self/status
                echo "Checking writable storage boundary"
                if touch /root/probe 2>/dev/null || touch /etc/modernizer-probe 2>/dev/null; then exit 51; fi
                echo isolated > /work/probe
                test "$(cat /work/probe)" = isolated
                test "$(df -Pk /work | awk 'NR==2 {print $2}')" -le 1945600
                echo ISOLATION_PROBE_OK
                """));
        return List.copyOf(command);
    }

    /** Fixed entrypoint, no guest-supplied arguments. Source is streamed via stdin. */
    static List<String> createWorker(UUID id, String imageId) {
        var command = base(id, imageId);
        command.addAll(List.of("--interactive", "--entrypoint", "/opt/modernizer/run.sh", imageId));
        return List.copyOf(command);
    }

    static List<String> createArtifactWorker(UUID id, String imageId) {
        var command = base(id, imageId);
        command.addAll(List.of("--interactive", "--entrypoint", "/opt/modernizer/run-artifacts.sh", imageId));
        return List.copyOf(command);
    }

    private static ArrayList<String> base(UUID id, String imageId) {
        if (imageId == null || !imageId.matches("sha256:[0-9a-f]{64}"))
            throw new IllegalArgumentException("Require a verified local image ID.");
        return new ArrayList<>(List.of("docker", "create",
                "--name", name(id), "--label", LABEL + "=" + id,
                "--pull", "never", "--network", "none", "--read-only",
                "--cap-drop", "ALL", "--security-opt", "no-new-privileges=true",
                "--user", "10001:10001", "--cpus", "2", "--memory", "3g",
                "--memory-swap", "3g", "--pids-limit", Integer.toString(PROCESS_LIMIT),
                "--tmpfs", "/work:rw,nosuid,nodev,mode=0700,uid=10001,gid=10001,size=1900m",
                "--tmpfs", "/tmp:rw,nosuid,nodev,mode=1777,size=64m",
                "--shm-size", "32m", "--workdir", "/work", "--init",
                "--log-driver", "local", "--log-opt", "max-size=1m", "--log-opt", "max-file=2",
                "--env", "HOME=/work"));
    }

    /** Encode only the trusted, fixed probe script so Windows process argument parsing cannot
     * corrupt embedded quotes or newlines. Decode and execute inside the restricted container. */
    static String shellTransport(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        return "printf %s " + encoded + " | base64 -d | /bin/sh -e";
    }
}
