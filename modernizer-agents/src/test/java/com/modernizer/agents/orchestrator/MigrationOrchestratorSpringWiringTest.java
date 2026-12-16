package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.port.CodeScanner;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = MigrationOrchestratorSpringWiringTest.TestConfig.class)
class MigrationOrchestratorSpringWiringTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({AgentsDefaultConfig.class, MigrationPlannerAgent.class, MigrationOrchestratorService.class})
    static class TestConfig {

        @Bean
        @Primary
        ChatModel stubChatModel() {
            ChatModel chatModel = mock(ChatModel.class);
            String planJson = """
                    {
                      "orderedSteps": [
                        {
                          "order": 1,
                          "title": "Upgrade pom.xml to Java 21 and Spring Boot 3.4",
                          "strategy": "OPENREWRITE_RECIPE",
                          "targetRecipeOrPrompt": "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4",
                          "targetFiles": ["pom.xml"]
                        },
                        {
                          "order": 2,
                          "title": "Migrate SecurityConfig to SecurityFilterChain",
                          "strategy": "AI_SEMANTIC_REFACTOR",
                          "targetRecipeOrPrompt": "Replace WebSecurityConfigurerAdapter with SecurityFilterChain",
                          "targetFiles": ["src/main/java/com/legacy/employee/config/SecurityConfig.java"]
                        }
                      ]
                    }
                    """;
            when(chatModel.call(any(Prompt.class)))
                    .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(planJson)))));
            return chatModel;
        }
    }

    @Autowired
    private MigrationOrchestratorService orchestratorService;

    @Test
    void wiresOrchestratorWithDefaultMockPortsAndPlannerInSpringContext() {
        MigrationRunReport report = orchestratorService.run(Path.of("benchmark-repos/legacy-employee-crud"));

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals("2.7.18", report.manifest().currentSpringBootVersion());
        assertEquals(5, report.manifest().baselineTestCount());
        assertEquals(2, report.plan().orderedSteps().size());
        assertEquals(StepStrategy.OPENREWRITE_RECIPE, report.plan().orderedSteps().get(0).strategy());
        assertEquals(StepStrategy.AI_SEMANTIC_REFACTOR, report.plan().orderedSteps().get(1).strategy());
        assertTrue(report.baselineResult().testsPassed());
        assertTrue(report.finalTestResult().testsPassed());
        assertNotNull(report.pullRequestReference());
    }

    @Test
    void defaultsBackOffWhenRealCodeScannerBeanIsPresent() {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
                .withUserConfiguration(AgentsDefaultConfig.class);

        contextRunner.run(ctx -> assertInstanceOf(MockCodeScanner.class, ctx.getBean(CodeScanner.class)));

        CodeScanner realScannerStub = repo -> new MigrationManifest(
                repo.toString(), "1.8", "2.6.0", List.of(), 0, Map.of()
        );
        contextRunner
                .withBean(CodeScanner.class, () -> realScannerStub)
                .run(ctx -> assertEquals("2.6.0", ctx.getBean(CodeScanner.class).scan(Path.of("repo")).currentSpringBootVersion()));
    }
}
