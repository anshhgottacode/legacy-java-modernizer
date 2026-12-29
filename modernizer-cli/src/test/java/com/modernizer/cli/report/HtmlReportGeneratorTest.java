package com.modernizer.cli.report;

import com.modernizer.agents.orchestrator.MigrationRunReport;
import com.modernizer.agents.orchestrator.OrchestratorState;
import com.modernizer.agents.orchestrator.RepairIterationMetric;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.IssueCategory;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlReportGeneratorTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-29T12:00:00Z");

    @TempDir
    Path tempDir;

    @Test
    void rendersCompletedRunWithTablesRiskBadgeLlmMetricsAndPrLink() {
        MigrationManifest manifest = new MigrationManifest(
                "/tmp/ws",
                "1.8",
                "2.7.18",
                List.of(new CodeIssue("pom.xml", 12, IssueCategory.POM_DEPENDENCY, "boot", "Old parent")),
                5,
                Map.of("EmployeeControllerTest.java", 10)
        );
        MigrationPlan plan = new MigrationPlan(List.of(
                new MigrationStep(1, "Upgrade Boot", StepStrategy.OPENREWRITE_RECIPE,
                        "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4", List.of("pom.xml")),
                new MigrationStep(2, "Migrate Security", StepStrategy.AI_SEMANTIC_REFACTOR,
                        "Replace WebSecurityConfigurerAdapter", List.of("SecurityConfig.java"))
        ));
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.COMPLETED,
                List.of(OrchestratorState.SCAN, OrchestratorState.COMPLETED),
                manifest,
                new TestRunResult(true, true, 5, 0, 54_200L, List.of(), List.of()),
                plan,
                new TestRunResult(true, true, 5, 0, 38_100L, List.of(), List.of()),
                1,
                new ReviewDecision(true, RiskLevel.MEDIUM, List.of(), List.of("CSRF remained disabled")),
                "deferred://cli-pr-creator",
                List.of(
                        new RepairIterationMetric(0, false, 2, 0, false),
                        new RepairIterationMetric(1, true, 0, 0, false)
                ),
                false
        );
        LlmUsageTracker tracker = new LlmUsageTracker();
        tracker.record("MigrationPlannerAgent", "qwen2.5-coder:7b", 300, 120, 420, 12_000L);
        tracker.record("AiRefactorAgent", "qwen2.5-coder:7b", 500, 250, 750, 18_500L);

        MigrationMetrics metrics = new MetricsCollector(Clock.fixed(FIXED_TIME, ZoneOffset.UTC)).collect(
                "https://github.com/org/legacy-app",
                Path.of("/tmp/ws"),
                report,
                tracker.snapshot(),
                "https://github.com/org/legacy-app/pull/42"
        );

        String html = new HtmlReportGenerator().render(metrics);

        assertTrue(html.contains("COMPLETED"));
        assertTrue(html.contains("badge-warn"));
        assertTrue(html.contains("MEDIUM"));
        assertTrue(html.contains("54.20 s"));
        assertTrue(html.contains("38.10 s"));
        assertTrue(html.contains("org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4"));
        assertTrue(html.contains("Replace WebSecurityConfigurerAdapter"));
        assertTrue(html.contains("CSRF remained disabled"));
        assertTrue(html.contains("MigrationPlannerAgent"));
        assertTrue(html.contains("AiRefactorAgent"));
        assertTrue(html.contains("1170"));
        assertTrue(html.contains("$0.00"));
        assertTrue(html.contains("https://github.com/org/legacy-app/pull/42"));
    }

    @Test
    void escapesUntrustedContentAndRendersEscalatedRollbackAndNotRunBadge() {
        String xssRepo = "<script>alert('repo')</script>";
        String xssReason = "<img src=x onerror=alert(1)>";
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.NEEDS_HUMAN_REVIEW,
                List.of(OrchestratorState.SCAN, OrchestratorState.NEEDS_HUMAN_REVIEW),
                null,
                new TestRunResult(true, true, 7, 0, 41_000L, List.of(), List.of()),
                null,
                new TestRunResult(false, false, 0, 0, 22_000L,
                        List.of(new CompilerError("SecurityConfig.java", 14, 9, "';' expected")), List.of()),
                2,
                new ReviewDecision(false, RiskLevel.HIGH, List.of(xssReason), List.of()),
                null,
                List.of(),
                true
        );

        MigrationMetrics metrics = new MetricsCollector().collect(xssRepo, null, report, null, null);
        String html = new HtmlReportGenerator().render(metrics);

        assertTrue(html.contains("NEEDS_HUMAN_REVIEW"));
        assertTrue(html.contains("badge-bad"));
        assertTrue(html.contains("HIGH"));
        assertTrue(html.contains("COMPILE_FAIL"));
        assertFalse(html.contains("<script>alert('repo')</script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertFalse(html.contains("<img src=x onerror=alert(1)>"));
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"));
    }

    @Test
    void writesStandaloneReportCreatingMissingParentDirectories() throws IOException {
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.COMPLETED,
                List.of(),
                null,
                null,
                null,
                null,
                0,
                null,
                null
        );
        MigrationMetrics metrics = new MetricsCollector().collect("demo-repo", null, report, null, null);
        Path target = tempDir.resolve("reports").resolve("nested").resolve("migration-report.html");

        Path written = new HtmlReportGenerator().writeReport(metrics, target);

        assertTrue(Files.isRegularFile(written));
        String content = Files.readString(written, StandardCharsets.UTF_8);
        assertTrue(content.contains("<!DOCTYPE html>"));
        assertTrue(content.contains("NOT_RUN"));
        assertTrue(content.contains("badge-neutral"));
    }
}
