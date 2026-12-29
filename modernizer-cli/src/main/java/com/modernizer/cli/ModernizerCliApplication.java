package com.modernizer.cli;

import com.modernizer.agents.orchestrator.AgentsDefaultConfig;
import com.modernizer.cli.UpgradeCommand.UpgradeRequest;
import com.modernizer.git.GitHubPrService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import picocli.CommandLine;
import picocli.CommandLine.IFactory;

import java.util.function.ToIntFunction;

/**
 * Non-web Spring Boot entry point executing the Picocli CLI and propagating its exit code.
 * Excludes {@link AgentsDefaultConfig} so alphabetical component scanning never registers
 * Week 3 mock ports ahead of {@code PartnerAPortsConfig}'s real scanner and Docker runner.
 */
@SpringBootApplication
@ComponentScan(
        basePackages = "com.modernizer",
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = AgentsDefaultConfig.class
        )
)
public class ModernizerCliApplication implements CommandLineRunner, ExitCodeGenerator {

    private final ToIntFunction<UpgradeRequest> upgradeHandler;
    private int exitCode;

    public ModernizerCliApplication(ToIntFunction<UpgradeRequest> upgradeHandler) {
        this.upgradeHandler = upgradeHandler;
    }

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(ModernizerCliApplication.class, args)));
    }

    @Override
    public void run(String... args) {
        IFactory factory = new IFactory() {
            @Override
            public <K> K create(Class<K> cls) throws Exception {
                if (cls == UpgradeCommand.class) {
                    return cls.cast(new UpgradeCommand(upgradeHandler));
                }
                return CommandLine.defaultFactory().create(cls);
            }
        };
        this.exitCode = new CommandLine(new ModernizerCommand(), factory).execute(args);
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    @Bean
    @ConditionalOnMissingBean(GitHubPrService.class)
    static GitHubPrService gitHubPrService() {
        return new GitHubPrService();
    }

    @Bean
    static ToIntFunction<UpgradeRequest> upgradeHandler(UpgradeExecutionService executionService) {
        return executionService::execute;
    }
}
