package com.modernizer.cli;

import com.modernizer.cli.UpgradeCommand.ExecutionMode;
import com.modernizer.cli.UpgradeCommand.UpgradeRequest;
import com.modernizer.cli.report.HtmlReportGenerator;
import com.modernizer.cli.report.MetricsCollector;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitHubPrService;
import com.modernizer.git.GitHubPrService.CreatedPullRequest;
import com.modernizer.git.GitHubPrService.GitHubRepo;
import com.modernizer.git.GitHubPrService.PullRequestSummary;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.scanner.AstIntegrityChecker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeExecutionServiceTest {

    @Test
    void dryRunPreservesPreExistingDisabledTestsAndSkipsPushAndPr(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("petclinic-like");
        Path testFile = sourceDir.resolve("src/test/java/CrashControllerTests.java");
        Files.createDirectories(testFile.getParent());
        Files.writeString(testFile, """
                import org.junit.jupiter.api.Disabled;
                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertTrue;

                @Disabled("pre-existing skip")
                class CrashControllerTests {
                    @Test
                    void skips() {
                        assertTrue(true);
                    }
                }
                """);

        CodeScanner scanner = repo -> new MigrationManifest(
                repo.toString(),
                "8",
                "2.7.3",
                List.of(),
                1,
                Map.of("src/test/java/CrashControllerTests.java", 1)
        );
        TestRunner runner = (repo, javaVersion) -> new TestRunResult(
                true, true, 1, 0, javaVersion == 8 ? 1000L : 1400L, List.of(), List.of()
        );
        AtomicReference<PullRequestSummary> prCalled = new AtomicReference<>();
        GitHubPrService fakePrService = new GitHubPrService() {
            @Override
            public CreatedPullRequest createPullRequest(GitHubRepo target, PullRequestSummary summary, String token) {
                prCalled.set(summary);
                return new CreatedPullRequest(99, "https://github.com/acme/repo/pull/99", "open");
            }
        };

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                scanner,
                runner,
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                fakePrService,
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "unused-token",
                new PrintStream(outBytes),
                new PrintStream(errBytes)
        );

        int exitCode = service.execute(new UpgradeRequest(sourceDir.toString(), false, 2));

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertNull(prCalled.get());
        String output = outBytes.toString();
        assertTrue(output.contains("Migration state: COMPLETED"));
        assertTrue(output.contains("approved=true"));
        assertTrue(output.contains("Dry-run complete"));
    }

    @Test
    void failsFastWhenOpenPrRequestedWithoutGitHubToken(@TempDir Path tempDir) {
        AtomicInteger scanCalls = new AtomicInteger();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> {
                    scanCalls.incrementAndGet();
                    throw new AssertionError("Scanner should not be called");
                },
                (repo, javaVersion) -> {
                    throw new AssertionError("TestRunner should not be called");
                },
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "   ",
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(errBytes)
        );

        int exitCode = service.execute(new UpgradeRequest("https://github.com/acme/legacy-app.git", true, 3));

        assertEquals(CommandLine.ExitCode.SOFTWARE, exitCode);
        assertEquals(0, scanCalls.get());
        assertTrue(errBytes.toString().contains("GITHUB_TOKEN"));
    }

    @Test
    void failsFastWhenOpenPrRequestedForLocalDirWithoutGitHubRemote(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("local-only");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");

        AtomicInteger scanCalls = new AtomicInteger();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> {
                    scanCalls.incrementAndGet();
                    throw new AssertionError("Scanner should not be called");
                },
                (repo, javaVersion) -> {
                    throw new AssertionError("TestRunner should not be called");
                },
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "ghp_valid",
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(errBytes)
        );

        int exitCode = service.execute(new UpgradeRequest(sourceDir.toString(), true, 3));

        assertEquals(CommandLine.ExitCode.SOFTWARE, exitCode);
        assertEquals(0, scanCalls.get());
        assertTrue(errBytes.toString().contains("origin"));
    }

    @Test
    void respectsMaxRetriesAndSkipsPrOnHumanReviewEscalation(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("failing-app");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");

        AtomicInteger jdk21Runs = new AtomicInteger();
        TestRunner runner = (repo, javaVersion) -> {
            if (javaVersion == 8) {
                return new TestRunResult(true, true, 2, 0, 500L, List.of(), List.of());
            }
            jdk21Runs.incrementAndGet();
            return new TestRunResult(false, false, 0, 0, 500L, List.of(), List.of());
        };
        AtomicReference<PullRequestSummary> prCalled = new AtomicReference<>();
        GitHubPrService fakePrService = new GitHubPrService() {
            @Override
            public CreatedPullRequest createPullRequest(GitHubRepo target, PullRequestSummary summary, String token) {
                prCalled.set(summary);
                return new CreatedPullRequest(1, "https://github.com/acme/repo/pull/1", "open");
            }
        };

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 2, Map.of()),
                runner,
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                fakePrService,
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "ghp_valid",
                new PrintStream(outBytes),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(new UpgradeRequest(sourceDir.toString(), false, 2));

        assertEquals(CommandLine.ExitCode.SOFTWARE, exitCode);
        // Attempt 0 (initial post-OpenRewrite check) + 2 repair attempts = 3 JDK 21 runs.
        assertEquals(3, jdk21Runs.get());
        assertNull(prCalled.get());
        assertTrue(outBytes.toString().contains("NEEDS_HUMAN_REVIEW"));
        assertTrue(outBytes.toString().contains("repairAttempts=2"));
    }

    @Test
    void pushesBranchAndCreatesPrWithFullReportMetrics(@TempDir Path tempDir) throws Exception {
        Path workspaceDir = tempDir.resolve("ws");
        Files.createDirectories(workspaceDir);

        AtomicReference<String> pushedBranch = new AtomicReference<>();
        AtomicReference<String> pushedToken = new AtomicReference<>();
        GitWorkspaceService fakeGit = new GitWorkspaceService() {
            @Override
            public Path cloneToTempWorkspace(String sourceUri) {
                return workspaceDir;
            }

            @Override
            public String currentBranch(Path dir) {
                return GitWorkspaceService.DEFAULT_BRANCH;
            }

            @Override
            public String baselineBranch(Path dir) {
                return "master";
            }

            @Override
            public void pushBranch(Path dir, String branchName, String authToken) {
                pushedBranch.set(branchName);
                pushedToken.set(authToken);
            }

            @Override
            public Optional<String> remoteUrl(Path dir, String remoteName) {
                return Optional.of("https://github.com/acme/legacy-app.git");
            }
        };

        AtomicReference<GitHubRepo> capturedRepo = new AtomicReference<>();
        AtomicReference<PullRequestSummary> capturedSummary = new AtomicReference<>();
        GitHubPrService fakePrService = new GitHubPrService() {
            @Override
            public CreatedPullRequest createPullRequest(GitHubRepo target, PullRequestSummary summary, String token) {
                capturedRepo.set(target);
                capturedSummary.set(summary);
                return new CreatedPullRequest(42, "https://github.com/acme/legacy-app/pull/42", "open");
            }
        };

        AtomicInteger jdk21Runs = new AtomicInteger();
        TestRunner runner = (repo, javaVersion) -> {
            if (javaVersion == 8) {
                return new TestRunResult(true, true, 5, 0, 1200L, List.of(), List.of());
            }
            if (jdk21Runs.incrementAndGet() == 1) {
                return new TestRunResult(true, false, 5, 1, 1300L, List.of(), List.of());
            }
            return new TestRunResult(true, true, 5, 0, 1500L, List.of(), List.of());
        };

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 0, Map.of()),
                runner,
                manifest -> new MigrationPlan(List.of(
                        new MigrationStep(1, "Upgrade Java", StepStrategy.OPENREWRITE_RECIPE,
                                "org.openrewrite.java.migrate.UpgradeToJava21", List.of("pom.xml"))
                )),
                fakeGit,
                fakePrService,
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "ghp_live_token",
                new PrintStream(outBytes),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(new UpgradeRequest("https://github.com/acme/legacy-app.git", true, 4));

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals(GitWorkspaceService.DEFAULT_BRANCH, pushedBranch.get());
        assertEquals("ghp_live_token", pushedToken.get());
        assertEquals(new GitHubRepo("acme", "legacy-app"), capturedRepo.get());
        assertNotNull(capturedSummary.get());
        assertEquals("master", capturedSummary.get().baseBranch());
        assertEquals(GitWorkspaceService.DEFAULT_BRANCH, capturedSummary.get().headBranch());
        assertEquals(1, capturedSummary.get().repairAttempts());
        assertEquals(1200L, capturedSummary.get().baselineResult().buildDurationMs());
        assertEquals(1500L, capturedSummary.get().finalResult().buildDurationMs());
        assertFalse(capturedSummary.get().rolledBack());
        assertTrue(outBytes.toString().contains("Opened pull request #42: https://github.com/acme/legacy-app/pull/42"));
    }

    @Test
    void writesHtmlReportWithPrUrlAndResetsPriorLlmUsageOnRun(@TempDir Path tempDir) throws Exception {
        Path workspaceDir = tempDir.resolve("ws");
        Files.createDirectories(workspaceDir);
        Path reportPath = tempDir.resolve("migration-report.html");

        GitWorkspaceService fakeGit = new GitWorkspaceService() {
            @Override
            public Path cloneToTempWorkspace(String sourceUri) {
                return workspaceDir;
            }

            @Override
            public String currentBranch(Path dir) {
                return GitWorkspaceService.DEFAULT_BRANCH;
            }

            @Override
            public String baselineBranch(Path dir) {
                return "main";
            }

            @Override
            public void pushBranch(Path dir, String branchName, String authToken) {
            }

            @Override
            public Optional<String> remoteUrl(Path dir, String remoteName) {
                return Optional.of("https://github.com/acme/legacy-app.git");
            }
        };
        GitHubPrService fakePrService = new GitHubPrService() {
            @Override
            public CreatedPullRequest createPullRequest(GitHubRepo target, PullRequestSummary summary, String token) {
                return new CreatedPullRequest(77, "https://github.com/acme/legacy-app/pull/77", "open");
            }
        };

        LlmUsageTracker tracker = new LlmUsageTracker();
        tracker.record("StalePreviousRun", "qwen2.5-coder:7b", 999, 999, 1998, 5000L);

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 0, Map.of()),
                (repo, javaVersion) -> new TestRunResult(true, true, 4, 0, 1100L, List.of(), List.of()),
                manifest -> {
                    tracker.record("MigrationPlannerAgent", "qwen2.5-coder:7b", 120, 80, 200, 1500L);
                    return new MigrationPlan(List.of());
                },
                fakeGit,
                fakePrService,
                new AstIntegrityChecker(),
                null,
                null,
                null,
                tracker,
                new MetricsCollector(),
                new HtmlReportGenerator(),
                reportPath,
                () -> "ghp_live_token",
                new PrintStream(outBytes),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(new UpgradeRequest("https://github.com/acme/legacy-app.git", true, 2));

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertTrue(Files.isRegularFile(reportPath));
        String html = Files.readString(reportPath);
        assertTrue(html.contains("COMPLETED"));
        assertTrue(html.contains("https://github.com/acme/legacy-app/pull/77"));
        assertTrue(html.contains("MigrationPlannerAgent"));
        assertTrue(html.contains("200 tokens"));
        assertFalse(html.contains("StalePreviousRun"));
        assertTrue(outBytes.toString().contains("Report: " + reportPath.toAbsolutePath().normalize()));
    }

    @Test
    void writesHtmlReportEvenWhenRunEscalatesToHumanReview(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("broken-app");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");
        Path reportPath = tempDir.resolve("reports").resolve("migration-report.html");

        TestRunner runner = (repo, javaVersion) -> javaVersion == 8
                ? new TestRunResult(true, true, 3, 0, 900L, List.of(), List.of())
                : new TestRunResult(false, false, 0, 0, 600L, List.of(), List.of());

        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 3, Map.of()),
                runner,
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                null,
                null,
                new LlmUsageTracker(),
                new MetricsCollector(),
                new HtmlReportGenerator(),
                reportPath,
                () -> "unused",
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(new UpgradeRequest(sourceDir.toString(), false, 1));

        assertEquals(CommandLine.ExitCode.SOFTWARE, exitCode);
        assertTrue(Files.isRegularFile(reportPath));
        String html = Files.readString(reportPath);
        assertTrue(html.contains("NEEDS_HUMAN_REVIEW"));
        assertTrue(html.contains("COMPILE_FAIL"));
        assertTrue(html.contains("NOT_RUN"));
    }

    @Test
    void openRewriteOnlyModeSkipsPlannerAndUsesZeroRetries(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("ow-only-app");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");

        AtomicInteger plannerCalls = new AtomicInteger();
        AtomicInteger jdk21Runs = new AtomicInteger();
        TestRunner runner = (repo, javaVersion) -> {
            if (javaVersion == 21) {
                jdk21Runs.incrementAndGet();
                return new TestRunResult(false, false, 0, 0, 300L, List.of(), List.of());
            }
            return new TestRunResult(true, true, 2, 0, 400L, List.of(), List.of());
        };

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 2, Map.of()),
                runner,
                manifest -> {
                    plannerCalls.incrementAndGet();
                    throw new AssertionError("Planner must be skipped in openrewrite-only mode");
                },
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "unused",
                new PrintStream(outBytes),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(
                new UpgradeRequest(sourceDir.toString(), false, 4, ExecutionMode.OPENREWRITE_ONLY)
        );

        assertEquals(CommandLine.ExitCode.SOFTWARE, exitCode);
        assertEquals(0, plannerCalls.get());
        assertEquals(1, jdk21Runs.get());
        String output = outBytes.toString();
        assertTrue(output.contains("Mode: openrewrite-only | maxRetries=0"));
        assertTrue(output.contains("repairAttempts=0"));
        assertTrue(output.contains("aiRepair=none, semanticReviewer=none"));
    }

    @Test
    void llmOnlyModeRunsPlannerAndLogsOpenRewriteDisabled(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("llm-only-app");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");

        AtomicInteger plannerCalls = new AtomicInteger();
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(repo.toString(), "8", "2.7.18", List.of(), 0, Map.of()),
                (repo, javaVersion) -> new TestRunResult(true, true, 0, 0, 200L, List.of(), List.of()),
                manifest -> {
                    plannerCalls.incrementAndGet();
                    return new MigrationPlan(List.of());
                },
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                null,
                null,
                () -> "unused",
                new PrintStream(outBytes),
                new PrintStream(new ByteArrayOutputStream())
        );

        int exitCode = service.execute(
                new UpgradeRequest(sourceDir.toString(), false, 2, ExecutionMode.LLM_ONLY)
        );

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals(1, plannerCalls.get());
        assertTrue(outBytes.toString().contains("Mode: llm-only | maxRetries=2"));
        assertTrue(outBytes.toString().contains("openRewrite=none"));
    }

    @Test
    void llmOnlyModeSkipsOversizedFilesWithWarningInsteadOfStalling(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("large-pom-app");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project>" + "x".repeat(UpgradeExecutionService.LLM_ONLY_MAX_FILE_CHARS + 100) + "</project>\n");

        AtomicInteger refactorCalls = new AtomicInteger();
        com.modernizer.refactor.ai.AiRefactorAgent stubAgent = new com.modernizer.refactor.ai.AiRefactorAgent(
                org.springframework.ai.chat.client.ChatClient.builder(
                        org.mockito.Mockito.mock(org.springframework.ai.chat.model.ChatModel.class)
                ),
                new com.fasterxml.jackson.databind.ObjectMapper()
        ) {
            @Override
            public com.modernizer.refactor.ai.CodePatch repairFile(
                    Path workspaceDir,
                    String relativeFilePath,
                    TestRunResult testRunResult,
                    String migrationGuidance
            ) {
                refactorCalls.incrementAndGet();
                throw new AssertionError("Oversized file must be skipped in llm-only mode");
            }
        };

        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        UpgradeExecutionService service = new UpgradeExecutionService(
                repo -> new MigrationManifest(
                        repo.toString(),
                        "8",
                        "2.7.3",
                        List.of(new com.modernizer.core.model.CodeIssue(
                                "pom.xml",
                                1,
                                com.modernizer.core.model.IssueCategory.POM_DEPENDENCY,
                                "spring-boot-starter-parent",
                                "Upgrade Boot"
                        )),
                        0,
                        Map.of()
                ),
                (repo, javaVersion) -> new TestRunResult(true, true, 0, 0, 100L, List.of(), List.of()),
                manifest -> new MigrationPlan(List.of()),
                new GitWorkspaceService(),
                new GitHubPrService(),
                new AstIntegrityChecker(),
                null,
                stubAgent,
                null,
                null,
                null,
                new MetricsCollector(),
                new HtmlReportGenerator(),
                null,
                () -> "unused",
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(errBytes)
        );

        int exitCode = service.execute(
                new UpgradeRequest(sourceDir.toString(), false, 0, ExecutionMode.LLM_ONLY)
        );

        assertEquals(CommandLine.ExitCode.OK, exitCode);
        assertEquals(0, refactorCalls.get());
        String errOutput = errBytes.toString();
        assertTrue(errOutput.contains("skipping pom.xml"));
        assertTrue(errOutput.contains("local context guard"));
    }
}
