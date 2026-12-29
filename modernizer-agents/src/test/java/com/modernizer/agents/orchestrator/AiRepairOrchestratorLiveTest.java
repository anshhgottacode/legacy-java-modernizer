package com.modernizer.agents.orchestrator;

import com.modernizer.agents.planner.MigrationPlannerAgent;
import com.modernizer.agents.reviewer.TestIntegrityChecker;
import com.modernizer.agents.reviewer.TestIntegrityReport;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.scanner.JavaParserCodeScanner;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = AiRepairOrchestratorLiveTest.TestConfig.class)
class AiRepairOrchestratorLiveTest {

    private static final String SECURITY_PATH = "src/main/java/com/legacy/employee/config/SecurityConfig.java";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({
            AgentsDefaultConfig.class,
            ModernizerPipelineConfig.class,
            MigrationPlannerAgent.class
    })
    static class TestConfig {
        @Bean
        @Primary
        CodeScanner javaParserCodeScanner() {
            return new JavaParserCodeScanner();
        }

        @Bean
        TestIntegrityChecker stubIntegrityChecker() {
            // Test fixture has no src/test/java; Partner A's AstIntegrityChecker replaces this in production.
            return (repo, manifest) -> new TestIntegrityReport(0, Map.of(), List.of(), List.of());
        }
    }

    @Autowired
    private MigrationPlannerAgent plannerAgent;

    @Autowired
    private CodeScanner codeScanner;

    @Autowired
    private MigrationOrchestratorService.PipelineHooks pipelineHooks;

    @Autowired
    private GitWorkspaceService gitWorkspaceService;

    @Test
    void repairsLegacySecurityConfigInGitWorkspaceWithLiveOllama(@TempDir Path tempDir) throws Exception {
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live AI repair orchestrator test: Ollama not reachable at 127.0.0.1:11434"
        );

        Path sourceRepo = tempDir.resolve("legacy-repo");
        Files.createDirectories(sourceRepo.resolve(SECURITY_PATH).getParent());
        Files.writeString(sourceRepo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-parent</artifactId>
                        <version>2.7.18</version>
                    </parent>
                    <groupId>com.legacy</groupId>
                    <artifactId>mini-sec</artifactId>
                    <version>0.0.1-SNAPSHOT</version>
                    <properties><java.version>1.8</java.version></properties>
                </project>
                """);
        Files.writeString(sourceRepo.resolve(SECURITY_PATH), """
                package com.legacy.employee.config;

                import org.springframework.context.annotation.Configuration;
                import org.springframework.security.config.annotation.web.builders.HttpSecurity;
                import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
                import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;

                @Configuration
                @EnableWebSecurity
                public class SecurityConfig extends WebSecurityConfigurerAdapter {
                    @Override
                    protected void configure(HttpSecurity http) throws Exception {
                        http.csrf().disable()
                            .authorizeRequests()
                            .antMatchers("/actuator/health").permitAll()
                            .anyRequest().authenticated()
                            .and().httpBasic();
                    }
                }
                """);

        Path workspace = gitWorkspaceService.prepareWorkspace(
                sourceRepo, tempDir.resolve("ws"), GitWorkspaceService.DEFAULT_BRANCH);

        AtomicInteger targetAttempts = new AtomicInteger();
        TestRunner simulatedSandbox = (repo, javaVersion) -> {
            if (javaVersion == 8) {
                return new TestRunResult(true, true, 1, 0, 500L, List.of(), List.of());
            }
            if (targetAttempts.incrementAndGet() == 1) {
                return new TestRunResult(
                        false, false, 0, 0, 700L,
                        List.of(new CompilerError(
                                "/workspace/" + SECURITY_PATH,
                                6,
                                78,
                                "cannot find symbol: class WebSecurityConfigurerAdapter"
                        )),
                        List.of()
                );
            }
            return new TestRunResult(true, true, 1, 0, 700L, List.of(), List.of());
        };

        MigrationOrchestratorService orchestrator = new MigrationOrchestratorService(
                codeScanner,
                simulatedSandbox,
                plannerAgent::plan,
                pipelineHooks,
                MigrationOrchestratorService.DEFAULT_MAX_REPAIR_RETRIES
        );

        MigrationRunReport report = orchestrator.run(workspace);
        String diff = gitWorkspaceService.diffFromBaseline(workspace);

        System.out.println("=== AiRepairOrchestratorLiveTest Diff ===\n" + diff);
        System.out.println("=== AiRepairOrchestratorLiveTest Review ===");
        System.out.println(report.reviewDecision());

        assertEquals(OrchestratorState.COMPLETED, report.finalState(),
                "Expected COMPLETED, reviewDecision=" + report.reviewDecision());
        assertEquals(1, report.repairAttempts());

        String patched = Files.readString(workspace.resolve(SECURITY_PATH));
        assertFalse(patched.contains("WebSecurityConfigurerAdapter"));
        assertTrue(patched.contains("SecurityFilterChain"));

        assertTrue(diff.contains("-public class SecurityConfig extends WebSecurityConfigurerAdapter"));
        assertTrue(diff.contains("SecurityFilterChain"));
        assertEquals(List.of(SECURITY_PATH), gitWorkspaceService.changedFilesFromBaseline(workspace));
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
