package com.modernizer.agents.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestFailure;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiRepairPipelineStepTest {

    private static final String SECURITY_PATH = "src/main/java/com/legacy/employee/config/SecurityConfig.java";
    private static final String TEST_PATH = "src/test/java/com/legacy/employee/EmployeeControllerTest.java";

    @Test
    void prioritizesCompilerErrorsThenTestFailuresThenPlanTargets(@TempDir Path tempDir) throws Exception {
        Path securityFile = tempDir.resolve(SECURITY_PATH);
        Path testFile = tempDir.resolve(TEST_PATH);
        Files.createDirectories(securityFile.getParent());
        Files.createDirectories(testFile.getParent());
        Files.writeString(securityFile, "class SecurityConfig {}");
        Files.writeString(testFile, "class EmployeeControllerTest {}");

        AiRepairPipelineStep step = new AiRepairPipelineStep(
                new AiRefactorAgent(ChatClient.builder(mock(ChatModel.class)), new ObjectMapper()),
                new GitWorkspaceService()
        );
        MigrationPlan plan = new MigrationPlan(List.of(new MigrationStep(
                1, "Migrate SecurityConfig", StepStrategy.AI_SEMANTIC_REFACTOR, "Use SecurityFilterChain", List.of(SECURITY_PATH)
        )));

        TestRunResult compileFail = new TestRunResult(
                false, false, 0, 0, 100L,
                List.of(
                        new CompilerError("/workspace/" + SECURITY_PATH, 5, 1, "cannot find symbol"),
                        new CompilerError("SecurityConfig.java", 7, 1, "duplicate file error")
                ),
                List.of(new TestFailure("com.legacy.employee.EmployeeControllerTest", "testGet", "500", "trace"))
        );
        assertEquals(List.of(SECURITY_PATH), step.selectTargetFiles(tempDir, plan, compileFail));

        TestRunResult testFailOnly = new TestRunResult(
                true, false, 1, 1, 100L,
                List.of(),
                List.of(new TestFailure("com.legacy.employee.EmployeeControllerTest", "testGet", "401", "trace"))
        );
        assertEquals(List.of(TEST_PATH), step.selectTargetFiles(tempDir, plan, testFailOnly));

        TestRunResult emptyFailure = new TestRunResult(true, false, 1, 1, 100L, List.of(), List.of());
        assertEquals(List.of(SECURITY_PATH), step.selectTargetFiles(tempDir, plan, emptyFailure));
    }

    @Test
    void repairsFailingFileAndCommitsPhaseInsideGitWorkspace(@TempDir Path tempDir) throws Exception {
        Path sourceRepo = tempDir.resolve("legacy-src");
        Files.createDirectories(sourceRepo.resolve(SECURITY_PATH).getParent());
        Files.writeString(sourceRepo.resolve("pom.xml"), "<project/>\n");
        Files.writeString(sourceRepo.resolve(SECURITY_PATH), """
                package com.legacy.employee.config;
                import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
                public class SecurityConfig extends WebSecurityConfigurerAdapter {}
                """);

        GitWorkspaceService gitService = new GitWorkspaceService();
        Path workspace = gitService.prepareWorkspace(sourceRepo, tempDir.resolve("ws"), GitWorkspaceService.DEFAULT_BRANCH);

        String patchedContent = """
                package com.legacy.employee.config;
                import org.springframework.context.annotation.Bean;
                import org.springframework.security.config.annotation.web.builders.HttpSecurity;
                import org.springframework.security.web.SecurityFilterChain;
                public class SecurityConfig {
                    @Bean
                    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                        return http.build();
                    }
                }
                """;
        String patchJson = new ObjectMapper().writeValueAsString(new com.modernizer.refactor.ai.CodePatch(
                SECURITY_PATH, patchedContent, "Replaced WebSecurityConfigurerAdapter"
        ));

        ChatModel stubModel = mock(ChatModel.class);
        when(stubModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(patchJson)))));

        AiRefactorAgent aiRefactorAgent = new AiRefactorAgent(ChatClient.builder(stubModel), new ObjectMapper());
        AiRepairPipelineStep repairStep = new AiRepairPipelineStep(aiRefactorAgent, gitService);

        MigrationOrchestratorService.PipelineHooks hooks = new MigrationOrchestratorService.PipelineHooks(
                (repo, plan) -> {},
                repairStep,
                MigrationOrchestratorService.PipelineHooks.noop().reviewer(),
                MigrationOrchestratorService.PipelineHooks.noop().prCreator()
        );

        AtomicInteger targetRuns = new AtomicInteger();
        TestRunner testRunner = (repo, javaVersion) -> {
            if (javaVersion == 8) {
                return new TestRunResult(true, true, 1, 0, 100L, List.of(), List.of());
            }
            if (targetRuns.incrementAndGet() == 1) {
                return new TestRunResult(
                        false, false, 0, 0, 100L,
                        List.of(new CompilerError("/workspace/" + SECURITY_PATH, 2, 72, "cannot find symbol: WebSecurityConfigurerAdapter")),
                        List.of()
                );
            }
            return new TestRunResult(true, true, 1, 0, 100L, List.of(), List.of());
        };

        MigrationPlan fixedPlan = new MigrationPlan(List.of(new MigrationStep(
                1, "Migrate SecurityConfig", StepStrategy.AI_SEMANTIC_REFACTOR, "Use SecurityFilterChain", List.of(SECURITY_PATH)
        )));

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                new MockCodeScanner(),
                testRunner,
                manifest -> fixedPlan,
                hooks,
                MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES
        );

        MigrationRunReport report = orchestrator.run(workspace);

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals(1, report.repairAttempts());
        assertTrue(Files.readString(workspace.resolve(SECURITY_PATH)).contains("SecurityFilterChain"));
        assertTrue(gitService.diffFromBaseline(workspace).contains("+    public SecurityFilterChain securityFilterChain"));
        assertEquals(List.of(SECURITY_PATH), gitService.changedFilesFromBaseline(workspace));
    }
}
