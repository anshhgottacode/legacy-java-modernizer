package com.modernizer.web;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ExternalWorkerPolicyTest {
    @Test void probeCommandHasStrictResourceAndIsolationPolicy() {
        UUID id = UUID.randomUUID();
        var args = ExternalWorkerPolicy.createProbe(id, "sha256:" + "a".repeat(64), false);
        assertEquals(List.of("docker", "create"), args.subList(0, 2));
        assertEquals(ExternalWorkerPolicy.name(id), value(args, "--name"));
        assertEquals("none", value(args, "--network"));
        assertEquals("never", value(args, "--pull"));
        assertEquals("10001:10001", value(args, "--user"));
        assertEquals("ALL", value(args, "--cap-drop"));
        assertEquals("no-new-privileges=true", value(args, "--security-opt"));
        assertEquals("2", value(args, "--cpus"));
        assertEquals("3g", value(args, "--memory"));
        assertEquals("3g", value(args, "--memory-swap"));
        assertEquals("256", value(args, "--pids-limit"));
        assertTrue(args.contains("--read-only"));
        assertTrue(value(args, "--tmpfs").contains("size=1900m"));
        assertEquals("HOME=/work", value(args, "--env"));
        for (String forbidden : List.of("--privileged", "--volume", "-v", "--mount", "--device",
                "--pid", "--ipc", "--env-file", "--publish", "-p", "--add-host"))
            assertFalse(args.contains(forbidden), forbidden);
    }

    @Test void workerUsesSamePolicyAndOnlyFixedEntrypoint() {
        String image = "sha256:" + "b".repeat(64);
        UUID id = UUID.randomUUID();
        var probe = ExternalWorkerPolicy.createProbe(id, image, false);
        var worker = ExternalWorkerPolicy.createWorker(id, image);
        assertEquals(probe.subList(0, probe.indexOf("--entrypoint")),
                worker.subList(0, worker.indexOf("--interactive")));
        assertEquals(List.of("--interactive", "--entrypoint", "/opt/modernizer/run.sh", image),
                worker.subList(worker.indexOf("--interactive"), worker.size()));
        assertThrows(IllegalArgumentException.class, () -> ExternalWorkerPolicy.createWorker(id, "worker:latest"));
    }

    @Test void refusesTagsAndCommandLineInjectionAsImageIdentity() {
        for (String image : List.of("maven:latest", "--privileged", "sha256:bad", "sha256:"+"a".repeat(64)+" --network host"))
            assertThrows(IllegalArgumentException.class, () -> ExternalWorkerPolicy.createProbe(UUID.randomUUID(), image, false));
    }

    @Test void windowsSafeProbeTransportRoundTripsQuotedMultilineShellScript() {
        String script = """
                test "$(printf '%s' 'two words')" = "two words"
                echo ISOLATION_PROBE_OK
                """;
        String command = ExternalWorkerPolicy.shellTransport(script);
        assertTrue(command.matches("printf %s [A-Za-z0-9+/=]+ [|] base64 -d [|] /bin/sh -e"));
        String encoded = command.split(" ")[2];
        assertEquals(script, new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8));
        var probe = ExternalWorkerPolicy.createProbe(UUID.randomUUID(), "sha256:" + "a".repeat(64), false);
        String actualCommand = probe.getLast();
        assertTrue(actualCommand.matches("printf %s [A-Za-z0-9+/=]+ [|] base64 -d [|] /bin/sh -e"));
        String decoded = new String(Base64.getDecoder().decode(actualCommand.split(" ")[2]), StandardCharsets.UTF_8);
        assertTrue(decoded.contains("test \"$(id -u)\" = 10001"));
        assertTrue(decoded.contains("ISOLATION_PROBE_OK"));
    }

    private static String value(List<String> command, String flag) { return command.get(command.indexOf(flag) + 1); }
}
