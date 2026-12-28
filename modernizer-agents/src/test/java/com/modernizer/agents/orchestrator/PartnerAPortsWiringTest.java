package com.modernizer.agents.orchestrator;

import com.modernizer.agents.orchestrator.MigrationOrchestratorService.PipelineHooks;
import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.core.mock.MockTestRunner;
import com.modernizer.core.model.IssueCategory;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.refactor.openrewrite.OpenRewriteResult;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import com.modernizer.sandbox.DockerImageManager;
import com.modernizer.sandbox.DockerTestRunner;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = PartnerAPortsWiringTest.TestConfig.class)
class PartnerAPortsWiringTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({
            PartnerAPortsConfig.class,
            AgentsDefaultConfig.class,
            MigrationPlannerAgent.class,
            MigrationOrchestratorService.class
    })
    static class TestConfig {

        static final AtomicBoolean DETERMINISTIC_HOOK_CALLED = new AtomicBoolean(false);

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
                        }
                      ]
                    }
                    """;
            when(chatModel.call(any(Prompt.class)))
                    .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(planJson)))));
            return chatModel;
        }

        @Bean
        @Primary
        TestRunner offlineTestRunnerStub() {
            return new MockTestRunner();
        }

        @Bean
        @Primary
        PipelineHooks testHooks() {
            return new PipelineHooks(
                    (repo, plan) -> DETERMINISTIC_HOOK_CALLED.set(true),
                    (repo, plan, failure, attempt) -> {},
                    (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                    (repo, plan, result, decision) -> "stub://pr/partner-a-wiring"
            );
        }
    }

    @Autowired
    private CodeScanner codeScanner;

    @Autowired
    private MigrationOrchestratorService orchestratorService;

    @Test
    void partnerAConfigSupersedesAllMockBeansInApplicationContextRunner(@TempDir Path emptyDir) {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
                .withUserConfiguration(PartnerAPortsConfig.class, AgentsDefaultConfig.class);

        contextRunner.run(ctx -> {
            assertEquals(1, ctx.getBeansOfType(CodeScanner.class).size());
            assertEquals(1, ctx.getBeansOfType(TestRunner.class).size());
            assertEquals(1, ctx.getBeansOfType(OpenRewriteRunner.class).size());
            assertEquals(1, ctx.getBeansOfType(PipelineHooks.class).size());

            assertInstanceOf(JavaParserCodeScanner.class, ctx.getBean(CodeScanner.class));
            assertInstanceOf(DockerTestRunner.class, ctx.getBean(TestRunner.class));

            PipelineHooks hooks = ctx.getBean(PipelineHooks.class);
            MigrationPlan plan = new MigrationPlan(List.of(new MigrationStep(
                    1,
                    "Upgrade",
                    StepStrategy.OPENREWRITE_RECIPE,
                    OpenRewriteRunner.RECIPE_UPGRADE_SPRING_BOOT_3_4,
                    List.of("pom.xml")
            )));
            // Proves PipelineHooks.deterministicRefactor delegates to OpenRewriteRunner.applyPlan
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> hooks.deterministicRefactor().accept(emptyDir, plan)
            );
            assertTrue(ex.getMessage().contains("No pom.xml found"));
        });
    }

    @Test
    void runsOrchestratorWithRealJavaParserCodeScannerOnBenchmarkRepo() {
        TestConfig.DETERMINISTIC_HOOK_CALLED.set(false);
        Path benchmarkRepo = resolveBenchmarkRepo();

        MigrationRunReport report = orchestratorService.run(benchmarkRepo);

        assertInstanceOf(JavaParserCodeScanner.class, codeScanner);
        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertTrue(TestConfig.DETERMINISTIC_HOOK_CALLED.get());
        // Real JavaParserCodeScanner detects 13 issues (vs MockCodeScanner's 4) and 10 assertions (3 assert* + 7 andExpect)
        assertEquals(13, report.manifest().issues().size());
        assertEquals(2, report.manifest().issues().stream()
                .filter(i -> i.category() == IssueCategory.POM_DEPENDENCY).count());
        assertEquals(10, report.manifest().issues().stream()
                .filter(i -> i.category() == IssueCategory.JAVAX_NAMESPACE).count());
        assertEquals(1, report.manifest().issues().stream()
                .filter(i -> i.category() == IssueCategory.SPRING_SECURITY_5).count());
        assertEquals(5, report.manifest().baselineTestCount());
        assertEquals(10, report.manifest().assertionsPerTestFile()
                .get("src/test/java/com/legacy/employee/EmployeeControllerTest.java"));
    }

    @Test
    void runsLivePartnerACheckpointOnIsolatedBenchmarkRepoWhenDockerAndOpenRewriteEnabled(@TempDir Path tempDir)
            throws IOException {
        Assumptions.assumeTrue(
                Boolean.getBoolean("modernizer.live.checkpoint"),
                "Skipping live Week 4 Partner A checkpoint (enable with -Dmodernizer.live.checkpoint=true)"
        );

        try (DockerImageManager imageManager = DockerImageManager.createDefault();
             DockerTestRunner dockerTestRunner = new DockerTestRunner(imageManager)) {
            Assumptions.assumeTrue(
                    imageManager.isDaemonReachable(),
                    "Skipping live Week 4 Partner A checkpoint: Docker Engine not reachable"
            );

            Path isolatedRepo = tempDir.resolve("legacy-employee-crud");
            copyDirectory(resolveBenchmarkRepo(), isolatedRepo);

            MigrationManifest manifest = codeScanner.scan(isolatedRepo);
            assertEquals(13, manifest.issues().size());

            TestRunResult baseline = dockerTestRunner.runTests(isolatedRepo, 8);
            assertTrue(baseline.compiled());
            assertTrue(baseline.testsPassed());
            assertEquals(5, baseline.totalTests());

            OpenRewriteResult rewriteResult = new OpenRewriteRunner().runDefaultRecipes(isolatedRepo);
            assertTrue(rewriteResult.success(), rewriteResult.logOutput());

            // After deterministic OpenRewrite, JDK 21 compile still surfaces semantic SecurityConfig/JUnit issues
            // that Partner B's AiRefactorAgent will resolve in the Week 4/5 repair loop.
            TestRunResult postRewriteJdk21 = dockerTestRunner.runTests(isolatedRepo, 21);
            assertFalse(postRewriteJdk21.testsPassed());
        }
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        return Files.isDirectory(fromRoot) ? fromRoot : Path.of("../benchmark-repos/legacy-employee-crud");
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        try (var stream = Files.walk(source)) {
            for (Path path : stream.toList()) {
                Path relative = source.relativize(path);
                if (relative.startsWith("target")) {
                    continue;
                }
                Path destination = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(path, destination);
                }
            }
        }
    }
}
