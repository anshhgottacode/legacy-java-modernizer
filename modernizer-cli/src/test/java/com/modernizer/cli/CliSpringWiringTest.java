package com.modernizer.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.agents.orchestrator.AiRepairPipelineStep;
import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.agents.reviewer.ReviewerAgent;
import com.modernizer.agents.reviewer.SemanticDiffReviewer;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitHubPrService;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import com.modernizer.sandbox.DockerTestRunner;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

class CliSpringWiringTest {

    // Mirrors real Spring Boot component scanning via ModernizerCliApplication alone
    // (no manually ordered PartnerAPortsConfig/AgentsDefaultConfig list).
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    StubAiConfig.class,
                    ModernizerCliApplication.class
            );

    @Test
    void componentScanRegistersRealPartnerAPortsInsteadOfMocks() {
        contextRunner.run(ctx -> {
            assertEquals(1, ctx.getBeansOfType(CodeScanner.class).size());
            assertEquals(1, ctx.getBeansOfType(TestRunner.class).size());
            assertInstanceOf(JavaParserCodeScanner.class, ctx.getBean(CodeScanner.class));
            assertInstanceOf(DockerTestRunner.class, ctx.getBean(TestRunner.class));

            assertNotNull(ctx.getBean(UpgradeExecutionService.class));
            assertNotNull(ctx.getBean(GitHubPrService.class));
            assertNotNull(ctx.getBean(ToIntFunction.class));
            assertNotNull(ctx.getBean(GitWorkspaceService.class));
            assertNotNull(ctx.getBean(OpenRewriteRunner.class));
            assertNotNull(ctx.getBean(AiRefactorAgent.class));
            assertNotNull(ctx.getBean(AiRepairPipelineStep.class));
            assertNotNull(ctx.getBean(SemanticDiffReviewer.class));
            assertNotNull(ctx.getBean(ReviewerAgent.class));
            assertEquals(1, ctx.getBeansOfType(LlmUsageTracker.class).size());
        });
    }

    @Configuration
    static class StubAiConfig {
        @Bean
        ChatClient.Builder chatClientBuilder() {
            ChatClient.Builder builder = mock(ChatClient.Builder.class);
            ChatClient client = mock(ChatClient.class);
            org.mockito.Mockito.when(builder.build()).thenReturn(client);
            return builder;
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        MigrationPlannerAgent migrationPlannerAgent(ChatClient.Builder builder, ObjectMapper mapper) {
            return new MigrationPlannerAgent(builder, mapper);
        }
    }
}
