package com.modernizer.cli;

import com.modernizer.cli.UpgradeCommand.ExecutionMode;
import com.modernizer.cli.UpgradeCommand.UpgradeRequest;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;
import picocli.CommandLine.IFactory;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModernizerCommandTest {

    @Test
    void parsesUpgradeCommandWithAllFlags() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        CommandLine cmd = createCommandLine(captured);

        int exitCode = cmd.execute(
                "upgrade",
                "--repo", "https://github.com/acme/legacy-app.git",
                "--open-pr",
                "--max-retries", "4"
        );

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals(
                new UpgradeRequest("https://github.com/acme/legacy-app.git", true, 4),
                captured.get()
        );
    }

    @Test
    void usesDefaultOpenPrFalseAndDefaultMaxRetries() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        CommandLine cmd = createCommandLine(captured);

        int exitCode = cmd.execute("upgrade", "--repo", "benchmark-repos/legacy-employee-crud");

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals("benchmark-repos/legacy-employee-crud", captured.get().repo());
        assertFalse(captured.get().openPr());
        assertEquals(UpgradeCommand.DEFAULT_MAX_RETRIES, captured.get().maxRetries());
    }

    @Test
    void allowsZeroMaxRetries() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        CommandLine cmd = createCommandLine(captured);

        int exitCode = cmd.execute("upgrade", "--repo", "local-repo", "--max-retries", "0");

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals(0, captured.get().maxRetries());
    }

    @Test
    void rejectsMissingRepoOption() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        StringWriter err = new StringWriter();
        CommandLine cmd = createCommandLine(captured);
        cmd.setErr(new PrintWriter(err));

        int exitCode = cmd.execute("upgrade");

        assertEquals(CommandLine.ExitCode.USAGE, exitCode);
        assertNull(captured.get());
        assertTrue(err.toString().contains("--repo"));
    }

    @Test
    void rejectsBlankRepoOption() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        StringWriter err = new StringWriter();
        CommandLine cmd = createCommandLine(captured);
        cmd.setErr(new PrintWriter(err));

        int exitCode = cmd.execute("upgrade", "--repo", "   ");

        assertEquals(CommandLine.ExitCode.USAGE, exitCode);
        assertNull(captured.get());
        assertTrue(err.toString().contains("blank"));
    }

    @Test
    void rejectsNegativeMaxRetries() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        StringWriter err = new StringWriter();
        CommandLine cmd = createCommandLine(captured);
        cmd.setErr(new PrintWriter(err));

        int exitCode = cmd.execute("upgrade", "--repo", "local-repo", "--max-retries", "-1");

        assertEquals(CommandLine.ExitCode.USAGE, exitCode);
        assertNull(captured.get());
        assertTrue(err.toString().contains("--max-retries"));
    }

    @Test
    void returnsUsageExitCodeWithoutSubcommand() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        StringWriter err = new StringWriter();
        CommandLine cmd = createCommandLine(captured);
        cmd.setErr(new PrintWriter(err));

        int exitCode = cmd.execute();

        assertEquals(CommandLine.ExitCode.USAGE, exitCode);
        assertNull(captured.get());
        assertTrue(err.toString().contains("upgrade"));
    }

    @Test
    void printsHelpWithExitCodeZero() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        StringWriter out = new StringWriter();
        CommandLine cmd = createCommandLine(captured);
        cmd.setOut(new PrintWriter(out));

        int exitCode = cmd.execute("upgrade", "--help");

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertNull(captured.get());
        assertTrue(out.toString().contains("--repo"));
        assertTrue(out.toString().contains("--open-pr"));
        assertTrue(out.toString().contains("--max-retries"));
        assertTrue(out.toString().contains("--mode"));
    }

    @Test
    void parsesExecutionModeFlagsAndRejectsInvalidMode() {
        AtomicReference<UpgradeRequest> captured = new AtomicReference<>();
        CommandLine cmd = createCommandLine(captured);

        assertEquals(CommandLine.ExitCode.OK, cmd.execute("upgrade", "--repo", "r", "--mode", "openrewrite-only"));
        assertEquals(ExecutionMode.OPENREWRITE_ONLY, captured.get().mode());

        assertEquals(CommandLine.ExitCode.OK, cmd.execute("upgrade", "--repo", "r", "--mode", "LLM-ONLY"));
        assertEquals(ExecutionMode.LLM_ONLY, captured.get().mode());

        StringWriter err = new StringWriter();
        cmd.setErr(new PrintWriter(err));
        assertEquals(CommandLine.ExitCode.USAGE, cmd.execute("upgrade", "--repo", "r", "--mode", "invalid"));
        assertTrue(err.toString().contains("--mode"));
    }

    private static CommandLine createCommandLine(AtomicReference<UpgradeRequest> captured) {
        IFactory factory = new IFactory() {
            @Override
            public <K> K create(Class<K> cls) throws Exception {
                if (cls == UpgradeCommand.class) {
                    return cls.cast(new UpgradeCommand(request -> {
                        captured.set(request);
                        return CommandLine.ExitCode.OK;
                    }));
                }
                return CommandLine.defaultFactory().create(cls);
            }
        };
        return new CommandLine(new ModernizerCommand(), factory);
    }
}
