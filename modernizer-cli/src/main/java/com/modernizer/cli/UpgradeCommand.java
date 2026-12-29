package com.modernizer.cli;

import com.modernizer.agents.orchestrator.MigrationOrchestratorService;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.ToIntFunction;

/**
 * {@code upgrade} subcommand parsing repository target, PR creation toggle, and repair retry budget.
 */
@Command(
        name = "upgrade",
        mixinStandardHelpOptions = true,
        description = "Modernize a Java 8 / Spring Boot 2.x repository to Java 21 / Spring Boot 3.x."
)
public class UpgradeCommand implements Callable<Integer> {

    public static final int DEFAULT_MAX_RETRIES = MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES;

    private final ToIntFunction<UpgradeRequest> handler;

    @Spec
    private CommandSpec spec;

    @Option(
            names = "--repo",
            required = true,
            paramLabel = "<url-or-path>",
            description = "Git repository URL or local directory path to modernize."
    )
    private String repo;

    @Option(
            names = "--open-pr",
            description = "Push the modernization branch and open a GitHub pull request."
    )
    private boolean openPr;

    @Option(
            names = "--max-retries",
            defaultValue = "3",
            paramLabel = "<n>",
            description = "Maximum AI self-repair attempts (default: ${DEFAULT-VALUE}, must be >= 0)."
    )
    private int maxRetries;

    public UpgradeCommand() {
        this(request -> {
            throw new IllegalStateException("No UpgradeRequest handler configured for " + request.repo());
        });
    }

    public UpgradeCommand(ToIntFunction<UpgradeRequest> handler) {
        this.handler = Objects.requireNonNull(handler, "handler must not be null");
    }

    @Override
    public Integer call() {
        if (repo == null || repo.isBlank()) {
            throw new ParameterException(spec.commandLine(), "--repo must not be blank");
        }
        if (maxRetries < 0) {
            throw new ParameterException(spec.commandLine(), "--max-retries must be >= 0, got: " + maxRetries);
        }
        return handler.applyAsInt(new UpgradeRequest(repo.trim(), openPr, maxRetries));
    }

    /**
     * Validated CLI inputs passed from {@link UpgradeCommand} to the execution handler.
     */
    public record UpgradeRequest(String repo, boolean openPr, int maxRetries) {
    }
}
