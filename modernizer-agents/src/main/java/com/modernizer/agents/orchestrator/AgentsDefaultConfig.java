package com.modernizer.agents.orchestrator;

import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.mock.MockTestRunner;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides Week 3 mock {@link CodeScanner} and {@link TestRunner} beans until
 * Partner A's real scanner and Docker sandbox implementations are registered.
 */
@Configuration
public class AgentsDefaultConfig {

    @Bean
    @ConditionalOnMissingBean(CodeScanner.class)
    public CodeScanner mockCodeScanner() {
        return new MockCodeScanner();
    }

    @Bean
    @ConditionalOnMissingBean(TestRunner.class)
    public TestRunner mockTestRunner() {
        return new MockTestRunner();
    }
}
