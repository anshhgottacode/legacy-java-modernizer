package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = MigrationOrchestratorLiveTest.TestConfig.class)
class MigrationOrchestratorLiveTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({AgentsDefaultConfig.class, MigrationPlannerAgent.class, MigrationOrchestratorService.class})
    static class TestConfig {
    }

    @Autowired
    private MigrationOrchestratorService orchestratorService;

    @Test
    void executesFullWeek3StateMachineEndToEndWithMocksAndLiveOllama() {
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live Ollama orchestrator test: Ollama not reachable at 127.0.0.1:11434"
        );

        MigrationRunReport report = orchestratorService.run(Path.of("benchmark-repos/legacy-employee-crud"));

        assertEquals(OrchestratorState.COMPLETED, report.finalState());
        assertEquals(
                List.of(
                        OrchestratorState.SCAN,
                        OrchestratorState.BASELINE_TEST,
                        OrchestratorState.PLAN,
                        OrchestratorState.DETERMINISTIC_REFACTOR,
                        OrchestratorState.TEST_LOOP,
                        OrchestratorState.REVIEW,
                        OrchestratorState.PR,
                        OrchestratorState.COMPLETED
                ),
                report.stateHistory()
        );
        assertEquals("2.7.18", report.manifest().currentSpringBootVersion());
        assertFalse(report.plan().orderedSteps().isEmpty());
        assertTrue(report.finalTestResult().testsPassed());
        assertTrue(report.reviewDecision().approved());
        assertNotNull(report.pullRequestReference());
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
