package com.modernizer.agents.orchestrator;

import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import com.modernizer.sandbox.DockerTestRunner;
import com.modernizer.sandbox.IsolatedWorkerTestRunner;
import java.nio.file.Path;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers Partner A's production {@link CodeScanner}, {@link TestRunner}, and
 * {@link OpenRewriteRunner} beans so {@link AgentsDefaultConfig}'s Week 3 mocks
 * automatically yield via {@link ConditionalOnMissingBean}.
 */
@Configuration
public class PartnerAPortsConfig {

    @Bean
    @ConditionalOnMissingBean(CodeScanner.class)
    public CodeScanner javaParserCodeScanner() {
        return new JavaParserCodeScanner();
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(TestRunner.class)
    public TestRunner dockerTestRunner() {
        return Boolean.getBoolean("modernizer.isolated-worker")
                ? new IsolatedWorkerTestRunner() : DockerTestRunner.createDefault();
    }

    @Bean
    @ConditionalOnMissingBean(OpenRewriteRunner.class)
    public OpenRewriteRunner openRewriteRunner() {
        return Boolean.getBoolean("modernizer.isolated-worker")
                ? new OpenRewriteRunner(Path.of("/opt/modernizer/mvn-safe")) : new OpenRewriteRunner();
    }
}
