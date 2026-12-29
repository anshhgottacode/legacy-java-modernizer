package com.modernizer.agents.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.agents.reviewer.AstIntegrityCheckerAdapter;
import com.modernizer.agents.reviewer.ReviewerAgent;
import com.modernizer.agents.reviewer.SemanticDiffReviewer;
import com.modernizer.agents.reviewer.TestIntegrityChecker;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.CodePatch;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import com.modernizer.sandbox.DockerTestRunner;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies Partner B's Week 4 pipeline (real {@code JavaParserCodeScanner}, {@code GitWorkspaceService},
 * {@code MigrationPlannerAgent}, {@code AiRefactorAgent}, and {@code MigrationOrchestratorService})
 * against an isolated workspace snapshot of {@code benchmark-repos/legacy-employee-crud}.
 */
@SpringBootTest(classes = LegacyEmployeeCrudIntegrationTest.TestConfig.class)
class LegacyEmployeeCrudIntegrationTest {

    private static final String SECURITY_PATH = "src/main/java/com/legacy/employee/config/SecurityConfig.java";
    private static final String EMPLOYEE_PATH = "src/main/java/com/legacy/employee/model/Employee.java";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({
            PartnerAPortsConfig.class,
            AgentsDefaultConfig.class,
            ModernizerPipelineConfig.class,
            MigrationPlannerAgent.class
    })
    static class TestConfig {

        @Bean
        @Primary
        ChatModel stubChatModel() throws Exception {
            ObjectMapper mapper = new ObjectMapper();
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
                          "targetFiles": ["%s"]
                        }
                      ]
                    }
                    """.formatted(SECURITY_PATH);

            String fixedSecurity = """
                    package com.legacy.employee.config;

                    import org.springframework.context.annotation.Bean;
                    import org.springframework.context.annotation.Configuration;
                    import org.springframework.security.config.Customizer;
                    import org.springframework.security.config.annotation.web.builders.HttpSecurity;
                    import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
                    import org.springframework.security.web.SecurityFilterChain;

                    @Configuration
                    @EnableWebSecurity
                    public class SecurityConfig {
                        @Bean
                        public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                            return http.csrf(csrf -> csrf.disable())
                                    .authorizeHttpRequests(auth -> auth
                                            .requestMatchers("/actuator/health").permitAll()
                                            .anyRequest().authenticated())
                                    .httpBasic(Customizer.withDefaults())
                                    .build();
                        }
                    }
                    """;
            String patchJson = mapper.writeValueAsString(
                    new CodePatch(SECURITY_PATH, fixedSecurity, "Migrated SecurityConfig to SecurityFilterChain.")
            );

            ChatModel chatModel = mock(ChatModel.class);
            when(chatModel.call(any(Prompt.class)))
                    .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(planJson)))))
                    .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(patchJson)))));
            return chatModel;
        }
    }

    @Autowired
    private CodeScanner codeScanner;

    @Autowired
    private MigrationPlannerAgent plannerAgent;

    @Autowired
    private GitWorkspaceService gitWorkspaceService;

    @Autowired
    private AiRepairPipelineStep repairStep;

    @Test
    void modernizesIsolatedSnapshotOfLegacyEmployeeCrudWithoutMutatingBenchmark(@TempDir Path tempDir) throws Exception {
        Path benchmarkRepo = resolveBenchmarkRepo();
        String originalBenchmarkSecurity = Files.readString(benchmarkRepo.resolve(SECURITY_PATH), StandardCharsets.UTF_8);

        Path workspace = gitWorkspaceService.prepareWorkspace(
                benchmarkRepo,
                tempDir.resolve("legacy-employee-ws"),
                GitWorkspaceService.DEFAULT_BRANCH
        );

        MigrationOrchestratorService.PipelineHooks hooks = new MigrationOrchestratorService.PipelineHooks(
                (repo, plan) -> applySimulatedOpenRewriteStep(repo, plan, gitWorkspaceService),
                repairStep,
                (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                (repo, plan, result, decision) -> "stub://pr/week4-benchmark"
        );

        AtomicInteger targetRuns = new AtomicInteger();
        TestRunner simulatedDockerRunner = (repo, javaVersion) -> {
            if (javaVersion == 8) {
                return new TestRunResult(true, true, 5, 0, 1000L, List.of(), List.of());
            }
            if (targetRuns.incrementAndGet() == 1) {
                return new TestRunResult(
                        false, false, 0, 0, 900L,
                        List.of(new CompilerError("/workspace/" + SECURITY_PATH, 7, 42, "cannot find symbol: WebSecurityConfigurerAdapter")),
                        List.of()
                );
            }
            return new TestRunResult(true, true, 5, 0, 1100L, List.of(), List.of());
        };

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                codeScanner,
                simulatedDockerRunner,
                plannerAgent::plan,
                hooks,
                MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES
        );

        MigrationRunReport report = orchestrator.run(workspace);

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals(1, report.repairAttempts());
        assertEquals("1.8", report.manifest().currentJavaVersion());
        assertEquals("2.7.18", report.manifest().currentSpringBootVersion());
        assertEquals(13, report.manifest().issues().size());
        assertEquals(5, report.manifest().baselineTestCount());

        String diff = gitWorkspaceService.diffFromBaseline(workspace);
        assertTrue(diff.contains("-        <java.version>1.8</java.version>"));
        assertTrue(diff.contains("+        <java.version>21</java.version>"));
        assertTrue(diff.contains("-import javax.persistence.Entity;"));
        assertTrue(diff.contains("+import jakarta.persistence.Entity;"));
        assertTrue(diff.contains("-public class SecurityConfig extends WebSecurityConfigurerAdapter"));
        assertTrue(diff.contains("+    public SecurityFilterChain securityFilterChain(HttpSecurity http)"));

        assertEquals(
                List.of("pom.xml", SECURITY_PATH, EMPLOYEE_PATH),
                gitWorkspaceService.changedFilesFromBaseline(workspace)
        );
        // Benchmark repo must remain unmodified
        assertEquals(originalBenchmarkSecurity, Files.readString(benchmarkRepo.resolve(SECURITY_PATH), StandardCharsets.UTF_8));
        assertFalse(Files.exists(benchmarkRepo.resolve(".git")));
    }

    @Test
    void wiresAllPartnerAAndPartnerBProductionBeansTogether(@TempDir Path tempDir) {
        ChatModel chatModel = mock(ChatModel.class);
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withBean(ChatClient.Builder.class, () -> ChatClient.builder(chatModel))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withUserConfiguration(
                        PartnerAPortsConfig.class,
                        AgentsDefaultConfig.class,
                        ModernizerPipelineConfig.class
                );

        runner.run(ctx -> {
            assertEquals(1, ctx.getBeansOfType(CodeScanner.class).size());
            assertEquals(1, ctx.getBeansOfType(TestRunner.class).size());
            assertEquals(1, ctx.getBeansOfType(OpenRewriteRunner.class).size());
            assertEquals(1, ctx.getBeansOfType(GitWorkspaceService.class).size());
            assertEquals(1, ctx.getBeansOfType(AiRepairPipelineStep.class).size());
            assertEquals(1, ctx.getBeansOfType(SemanticDiffReviewer.class).size());
            assertEquals(1, ctx.getBeansOfType(TestIntegrityChecker.class).size());
            assertInstanceOf(AstIntegrityCheckerAdapter.class, ctx.getBean(TestIntegrityChecker.class));
            assertEquals(1, ctx.getBeansOfType(ReviewerAgent.class).size());
            assertEquals(1, ctx.getBeansOfType(MigrationOrchestratorService.PipelineHooks.class).size());
            assertInstanceOf(JavaParserCodeScanner.class, ctx.getBean(CodeScanner.class));
            assertInstanceOf(DockerTestRunner.class, ctx.getBean(TestRunner.class));

            // Partner A's real AstIntegrityChecker blocks missing baseline test files via PipelineHooks.reviewer.
            MigrationOrchestratorService.PipelineHooks hooks =
                    ctx.getBean(MigrationOrchestratorService.PipelineHooks.class);
            ReviewDecision blocked = hooks.reviewer().review(
                    tempDir,
                    new com.modernizer.core.model.MigrationManifest(
                            "repo", "8", "2.7.18", List.of(), 5,
                            Map.of("src/test/java/MissingTest.java", 3)
                    ),
                    new MigrationPlan(List.of()),
                    new TestRunResult(true, true, 5, 0, 10L, List.of(), List.of())
            );
            assertFalse(blocked.approved());
            assertEquals(RiskLevel.HIGH, blocked.riskLevel());
            assertTrue(blocked.blockedReasons().stream().anyMatch(r -> r.contains("Test file deleted")));
            assertTrue(blocked.blockedReasons().stream().anyMatch(r -> r.contains("Test count dropped: 5 -> 0")));
        });

        // A custom TestIntegrityChecker bean overrides the default AstIntegrityCheckerAdapter.
        runner.withBean(
                TestIntegrityChecker.class,
                () -> (repo, manifest) -> null
        ).run(ctx -> {
            MigrationOrchestratorService.PipelineHooks hooks =
                    ctx.getBean(MigrationOrchestratorService.PipelineHooks.class);
            ReviewDecision decision = hooks.reviewer().review(
                    tempDir,
                    new com.modernizer.core.model.MigrationManifest("repo", "8", "2.7.18", List.of(), 0, Map.of()),
                    new MigrationPlan(List.of()),
                    new TestRunResult(true, true, 0, 0, 10L, List.of(), List.of())
            );
            assertFalse(decision.approved());
            assertEquals(RiskLevel.HIGH, decision.riskLevel());
            assertTrue(decision.blockedReasons().getFirst().contains("returned no report"));
        });
    }

    private static void applySimulatedOpenRewriteStep(
            Path repo,
            MigrationPlan plan,
            GitWorkspaceService gitService
    ) {
        try {
            Path pom = repo.resolve("pom.xml");
            Files.writeString(pom, Files.readString(pom).replace("<java.version>1.8</java.version>", "<java.version>21</java.version>"));
            Path employee = repo.resolve(EMPLOYEE_PATH);
            Files.writeString(employee, Files.readString(employee).replace("javax.persistence.", "jakarta.persistence."));
            gitService.commitPhase(repo, "refactor(openrewrite): deterministic migration");
        } catch (Exception ex) {
            throw new IllegalStateException("Simulated deterministic refactor failed", ex);
        }
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos/legacy-employee-crud");
    }
}
