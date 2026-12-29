package com.modernizer.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

import java.util.concurrent.Callable;

/**
 * Root Picocli command exposing {@code modernizer upgrade ...}.
 */
@Command(
        name = "modernizer",
        mixinStandardHelpOptions = true,
        version = "0.1.0-SNAPSHOT",
        description = "Multi-agent Java 8 / Spring Boot 2.x to Java 21 / Spring Boot 3.x modernizer.",
        subcommands = UpgradeCommand.class
)
public class ModernizerCommand implements Callable<Integer> {

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return CommandLine.ExitCode.USAGE;
    }
}
