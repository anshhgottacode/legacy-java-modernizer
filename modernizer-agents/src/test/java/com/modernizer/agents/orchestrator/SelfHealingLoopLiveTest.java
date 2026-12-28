package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.git.GitWorkspaceService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full live Week 5 self-healing loop checkpoint:
 * {@code JavaParserCodeScanner -> DockerTestRunner(JDK 8) -> MigrationPlannerAgent(Ollama)
 * -> OpenRewriteRunner -> DockerTestRunner(JDK 21) <-> AiRefactorAgent(Ollama) -> GitWorkspaceService}.
 *
 * <p>Disabled by default; enable with {@code -Dmodernizer.live.week5=true}.
 */
@SpringBootTest(classes = SelfHealingLoopLiveTest.LiveConfig.class)
class SelfHealingLoopLiveTest {

    private static final String SECURITY_PATH = "src/main/java/com/legacy/employee/config/SecurityConfig.java";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({
            PartnerAPortsConfig.class,
            AgentsDefaultConfig.class,
            ModernizerPipelineConfig.class,
            MigrationPlannerAgent.class,
            MigrationOrchestratorService.class
    })
    static class LiveConfig {
    }

    @Autowired
    private MigrationOrchestratorService orchestratorService;

    @Autowired
    private GitWorkspaceService gitWorkspaceService;

    @Test
    void runsFullLiveSelfHealingLoopOnIsolatedLegacyEmployeeCrud(@TempDir Path tempDir) throws IOException {
        Assumptions.assumeTrue(
                Boolean.getBoolean("modernizer.live.week5"),
                "Skipping live Week 5 self-healing checkpoint (enable with -Dmodernizer.live.week5=true)"
        );
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live Week 5 self-healing checkpoint: Ollama not reachable at 127.0.0.1:11434"
        );

        Path benchmarkRepo = resolveBenchmarkRepo();
        String originalSecurity = Files.readString(benchmarkRepo.resolve(SECURITY_PATH), StandardCharsets.UTF_8);

        Path workspace = gitWorkspaceService.prepareWorkspace(
                benchmarkRepo,
                tempDir.resolve("legacy-employee-week5-ws"),
                GitWorkspaceService.DEFAULT_BRANCH
        );

        MigrationRunReport report = orchestratorService.run(workspace);

        System.out.println("=== Week 5 Live Self-Healing Report ===");
        System.out.println("Final state: " + report.finalState());
        System.out.println("State history: " + report.stateHistory());
        System.out.println("Repair attempts: " + report.repairAttempts());
        System.out.println("Rolled back: " + report.rolledBack());
        System.out.println("Plan steps: " + report.plan().orderedSteps());
        System.out.println("Repair history: " + report.repairHistory());
        System.out.println("Final test result: " + report.finalTestResult());
        System.out.println("Changed files: " + gitWorkspaceService.changedFilesFromBaseline(workspace));
        System.out.println("Unified diff:\n" + gitWorkspaceService.diffFromBaseline(workspace));

        assertEquals(13, report.manifest().issues().size());
        assertTrue(report.baselineResult().compiled());
        assertTrue(report.baselineResult().testsPassed());
        assertEquals(5, report.baselineResult().totalTests());
        assertFalse(report.repairHistory().isEmpty());
        assertTrue(report.repairAttempts() <= MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES);
        assertTrue(
                report.finalState() == OrchestratorState.COMPLETED
                        || report.finalState() == OrchestratorState.NEEDS_HUMAN_REVIEW
        );

        // Benchmark repository must stay strictly unmodified
        assertEquals(originalSecurity, Files.readString(benchmarkRepo.resolve(SECURITY_PATH), StandardCharsets.UTF_8));
        assertFalse(Files.exists(benchmarkRepo.resolve(".git")));
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        return Files.isDirectory(fromRoot) ? fromRoot : Path.of("../benchmark-repos/legacy-employee-crud");
    }

    private static boolean isOllamaReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 11434), 500);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
