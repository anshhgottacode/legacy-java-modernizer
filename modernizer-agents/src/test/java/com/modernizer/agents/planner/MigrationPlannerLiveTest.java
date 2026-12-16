package com.modernizer.agents.planner;

import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = MigrationPlannerLiveTest.TestConfig.class)
class MigrationPlannerLiveTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(MigrationPlannerAgent.class)
    static class TestConfig {
    }

    @Autowired
    private MigrationPlannerAgent plannerAgent;

    @Test
    void generatesMigrationPlanFromMockManifestWithLiveOllama() {
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live Ollama planner test: Ollama not reachable at 127.0.0.1:11434"
        );

        MigrationManifest manifest = new MockCodeScanner().scan(Path.of("benchmark-repos/legacy-employee-crud"));
        MigrationPlan plan = plannerAgent.plan(manifest);

        assertNotNull(plan);
        assertFalse(plan.orderedSteps().isEmpty());
        assertTrue(plan.orderedSteps().stream().allMatch(step -> step.strategy() != null));
        for (int i = 1; i < plan.orderedSteps().size(); i++) {
            assertTrue(
                    plan.orderedSteps().get(i).order() >= plan.orderedSteps().get(i - 1).order(),
                    "Expected orderedSteps sorted in ascending order"
            );
        }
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
