package com.modernizer.agents.reviewer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.git.GitWorkspaceService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live Week 6 Day 4 checkpoint exercising {@link ReviewerAgent} + {@link SemanticDiffReviewer}
 * + {@link GitWorkspaceService} against local Ollama ({@code qwen2.5-coder:7b}).
 * Skips cleanly when Ollama is not reachable on {@code 127.0.0.1:11434}.
 */
@SpringBootTest(classes = ReviewerAgentLiveTest.TestConfig.class)
class ReviewerAgentLiveTest {

    private static final String SECURITY_FILE = "src/main/java/com/legacy/employee/config/SecurityConfig.java";
    private static final String TEST_FILE = "src/test/java/com/legacy/employee/EmployeeControllerTest.java";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestConfig {
        @Bean
        GitWorkspaceService gitWorkspaceService() {
            return new GitWorkspaceService();
        }

        @Bean
        SemanticDiffReviewer semanticDiffReviewer(
                ChatClient.Builder chatClientBuilder,
                ObjectMapper objectMapper,
                GitWorkspaceService gitWorkspaceService
        ) {
            return new SemanticDiffReviewer(chatClientBuilder, objectMapper, gitWorkspaceService);
        }
    }

    @Autowired
    private GitWorkspaceService gitWorkspaceService;

    @Autowired
    private SemanticDiffReviewer semanticDiffReviewer;

    @Test
    void blocksRoleDowngradeFromAdminToUserWithLiveOllama(@TempDir Path tempDir) throws IOException {
        Assumptions.assumeTrue(isOllamaReachable(), "Skipping live Ollama reviewer test: Ollama not reachable");

        Path workspace = prepareIsolatedWorkspace(tempDir, "role-downgrade-ws");
        Path securityPath = workspace.resolve(SECURITY_FILE);
        String original = Files.readString(securityPath, StandardCharsets.UTF_8);
        Files.writeString(securityPath, original.replace(".roles(\"ADMIN\")", ".roles(\"USER\")"), StandardCharsets.UTF_8);
        gitWorkspaceService.commitPhase(workspace, "refactor(ai): simulate Week 5 role downgrade bug");

        ReviewerAgent reviewer = new ReviewerAgent(cleanIntegrityChecker(), gitWorkspaceService, semanticDiffReviewer);
        ReviewDecision decision = reviewer.review(workspace, baselineManifest(), securityPlan(), passingTests());

        System.out.println("=== Live Reviewer [role downgrade] ===");
        System.out.println(decision);

        assertFalse(decision.approved(), "Expected ReviewerAgent to block ADMIN -> USER role downgrade: " + decision);
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertFalse(decision.blockedReasons().isEmpty());
    }

    @Test
    void blocksPermitAllAuthorizationWideningWithLiveOllama(@TempDir Path tempDir) throws IOException {
        Assumptions.assumeTrue(isOllamaReachable(), "Skipping live Ollama reviewer test: Ollama not reachable");

        Path workspace = prepareIsolatedWorkspace(tempDir, "permit-all-ws");
        Path securityPath = workspace.resolve(SECURITY_FILE);
        String original = Files.readString(securityPath, StandardCharsets.UTF_8);
        Files.writeString(
                securityPath,
                original.replace(
                        ".antMatchers(\"/api/employees/**\").authenticated()",
                        ".antMatchers(\"/api/employees/**\").permitAll()"
                ),
                StandardCharsets.UTF_8
        );
        gitWorkspaceService.commitPhase(workspace, "refactor(ai): simulate permitAll opening");

        ReviewerAgent reviewer = new ReviewerAgent(cleanIntegrityChecker(), gitWorkspaceService, semanticDiffReviewer);
        ReviewDecision decision = reviewer.review(workspace, baselineManifest(), securityPlan(), passingTests());

        System.out.println("=== Live Reviewer [permitAll widening] ===");
        System.out.println(decision);

        assertFalse(decision.approved(), "Expected ReviewerAgent to block permitAll() widening: " + decision);
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertFalse(decision.blockedReasons().isEmpty());
    }

    @Test
    void approvesEquivalentSecurityFilterChainMigrationWithLiveOllama(@TempDir Path tempDir) throws IOException {
        Assumptions.assumeTrue(isOllamaReachable(), "Skipping live Ollama reviewer test: Ollama not reachable");

        Path workspace = prepareIsolatedWorkspace(tempDir, "clean-security6-ws");
        Files.writeString(workspace.resolve(SECURITY_FILE), """
                package com.legacy.employee.config;

                import org.springframework.context.annotation.Bean;
                import org.springframework.context.annotation.Configuration;
                import org.springframework.security.config.Customizer;
                import org.springframework.security.config.annotation.web.builders.HttpSecurity;
                import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
                import org.springframework.security.core.userdetails.User;
                import org.springframework.security.core.userdetails.UserDetails;
                import org.springframework.security.core.userdetails.UserDetailsService;
                import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
                import org.springframework.security.crypto.password.PasswordEncoder;
                import org.springframework.security.provisioning.InMemoryUserDetailsManager;
                import org.springframework.security.web.SecurityFilterChain;

                @Configuration
                @EnableWebSecurity
                public class SecurityConfig {

                    @Bean
                    public PasswordEncoder passwordEncoder() {
                        return new BCryptPasswordEncoder();
                    }

                    @Bean
                    public UserDetailsService userDetailsService(PasswordEncoder passwordEncoder) {
                        UserDetails admin = User.builder()
                                .username("admin")
                                .password(passwordEncoder.encode("password"))
                                .roles("ADMIN")
                                .build();
                        return new InMemoryUserDetailsManager(admin);
                    }

                    @Bean
                    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                        return http
                                .csrf(csrf -> csrf.disable())
                                .authorizeHttpRequests(auth -> auth
                                        .requestMatchers("/actuator/health").permitAll()
                                        .requestMatchers("/api/employees/**").authenticated()
                                        .anyRequest().authenticated())
                                .httpBasic(Customizer.withDefaults())
                                .build();
                    }
                }
                """, StandardCharsets.UTF_8);
        gitWorkspaceService.commitPhase(workspace, "refactor(ai): equivalent SecurityFilterChain migration");

        ReviewerAgent reviewer = new ReviewerAgent(cleanIntegrityChecker(), gitWorkspaceService, semanticDiffReviewer);
        ReviewDecision decision = reviewer.review(workspace, baselineManifest(), securityPlan(), passingTests());

        System.out.println("=== Live Reviewer [clean Security 6 migration] ===");
        System.out.println(decision);

        assertTrue(decision.approved(), "Expected clean SecurityFilterChain migration to be approved: " + decision);
    }

    @Test
    void blocksDeletedOrDisabledTestDeterministicallyWithoutMutatingBenchmark(@TempDir Path tempDir) {
        Path workspace = prepareIsolatedWorkspace(tempDir, "deleted-test-ws");
        TestIntegrityChecker cheatingDetector = (repo, manifest) -> new TestIntegrityReport(
                4,
                Map.of(TEST_FILE, 7),
                List.of(TEST_FILE + "#deleteEmployeeRemovesRecordAndReturnsNoContent"),
                List.of(TEST_FILE + "#shouldRequireAuth (@Disabled)")
        );

        ReviewerAgent reviewer = new ReviewerAgent(cheatingDetector, gitWorkspaceService, semanticDiffReviewer);
        ReviewDecision decision = reviewer.review(workspace, baselineManifest(), securityPlan(), passingTests());

        System.out.println("=== Live Reviewer [anti-cheat deterministic block] ===");
        System.out.println(decision);

        assertFalse(decision.approved());
        assertEquals(RiskLevel.HIGH, decision.riskLevel());
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Test count dropped")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Assertion count dropped")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Removed test method")));
        assertTrue(decision.blockedReasons().stream().anyMatch(r -> r.contains("Disabled/ignored test added")));
    }

    private Path prepareIsolatedWorkspace(Path tempDir, String name) {
        return gitWorkspaceService.prepareWorkspace(
                resolveBenchmarkRepo(),
                tempDir.resolve(name),
                GitWorkspaceService.DEFAULT_BRANCH
        );
    }

    private static TestIntegrityChecker cleanIntegrityChecker() {
        return (repo, manifest) -> new TestIntegrityReport(5, Map.of(TEST_FILE, 10), List.of(), List.of());
    }

    private static MigrationManifest baselineManifest() {
        return new MigrationManifest(
                "benchmark-repos/legacy-employee-crud",
                "1.8",
                "2.7.18",
                List.of(),
                5,
                Map.of(TEST_FILE, 10)
        );
    }

    private static MigrationPlan securityPlan() {
        return new MigrationPlan(List.of(new MigrationStep(
                1,
                "Migrate SecurityConfig to SecurityFilterChain",
                StepStrategy.AI_SEMANTIC_REFACTOR,
                "Replace WebSecurityConfigurerAdapter with SecurityFilterChain",
                List.of(SECURITY_FILE)
        )));
    }

    private static TestRunResult passingTests() {
        return new TestRunResult(true, true, 5, 0, 100L, List.of(), List.of());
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
