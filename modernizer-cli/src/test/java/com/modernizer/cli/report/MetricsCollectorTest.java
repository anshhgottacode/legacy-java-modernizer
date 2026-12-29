package com.modernizer.cli.report;

import com.modernizer.agents.orchestrator.MigrationRunReport;
import com.modernizer.agents.orchestrator.OrchestratorState;
import com.modernizer.agents.orchestrator.RepairIterationMetric;
import com.modernizer.cli.report.MigrationMetrics.AgentUsageSummary;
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

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricsCollectorTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-29T12:00:00Z");

    @Test
    void collectsCompletedRunWithPlanSplitLlmRollupAndZeroCost() {
        MigrationManifest manifest = new MigrationManifest(
                "/tmp/ws",
                "1.8",
                "2.7.18",
                List.of(new CodeIssue("pom.xml", 12, IssueCategory.POM_DEPENDENCY, "spring-boot-starter-parent", "Old parent")),
                5,
                Map.of("EmployeeControllerTest.java", 10)
        );
        TestRunResult baseline = new TestRunResult(true, true, 5, 0, 54_200L, List.of(), List.of());
        TestRunResult after = new TestRunResult(true, true, 5, 0, 38_100L, List.of(), List.of());
        MigrationPlan plan = new MigrationPlan(List.of(
                new MigrationStep(1, "Upgrade Boot", StepStrategy.OPENREWRITE_RECIPE,
                        "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4", List.of("pom.xml")),
                new MigrationStep(2, "Migrate Security", StepStrategy.AI_SEMANTIC_REFACTOR,
                        "Replace WebSecurityConfigurerAdapter", List.of("SecurityConfig.java"))
        ));
        ReviewDecision decision = new ReviewDecision(
                true,
                RiskLevel.MEDIUM,
                List.of(),
                List.of("CSRF remained disabled (already disabled in baseline)")
        );
        List<RepairIterationMetric> history = List.of(
                new RepairIterationMetric(0, false, 2, 0, false),
                new RepairIterationMetric(1, true, 0, 0, false)
        );
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.COMPLETED,
                List.of(OrchestratorState.SCAN, OrchestratorState.COMPLETED),
                manifest,
                baseline,
                plan,
                after,
                1,
                decision,
                "deferred://cli-pr-creator",
                history,
                false
        );

        LlmUsageTracker tracker = new LlmUsageTracker();
        tracker.record("MigrationPlannerAgent", "qwen2.5-coder:7b", 300, 120, 420, 12_000L);
        tracker.record("AiRefactorAgent", "qwen2.5-coder:7b", 500, 250, 750, 18_500L);
        tracker.record("AiRefactorAgent", "qwen2.5-coder:7b", 400, 200, 600, 15_000L);
        tracker.record("SemanticDiffReviewer", "qwen2.5-coder:7b", 250, 80, 330, 9_500L);

        MetricsCollector collector = new MetricsCollector(Clock.fixed(FIXED_TIME, ZoneOffset.UTC));
        MigrationMetrics metrics = collector.collect(
                "https://github.com/org/legacy-app",
                Path.of("/tmp/ws"),
                report,
                tracker.snapshot(),
                "https://github.com/org/legacy-app/pull/42"
        );

        assertEquals(FIXED_TIME, metrics.generatedAt());
        assertEquals("1.8", metrics.detectedJavaVersion());
        assertEquals("2.7.18", metrics.detectedSpringBootVersion());
        assertEquals(1, metrics.issuesDetected());
        assertEquals("5/5", metrics.before().passRateLabel());
        assertEquals(54_200L, metrics.before().buildDurationMs());
        assertEquals("5/5", metrics.after().passRateLabel());
        assertEquals(38_100L, metrics.after().buildDurationMs());
        assertEquals(1, metrics.openRewriteSteps().size());
        assertEquals(1, metrics.aiRefactorSteps().size());
        assertEquals(1, metrics.repairAttempts());
        assertFalse(metrics.rolledBack());
        assertEquals(2, metrics.repairHistory().size());
        assertTrue(metrics.reviewExecuted());
        assertTrue(metrics.reviewApproved());
        assertEquals("MEDIUM", metrics.riskBadgeLabel());
        assertEquals(1, metrics.warnings().size());
        assertEquals("$0.00", metrics.estimatedCostUsd());
        assertEquals("https://github.com/org/legacy-app/pull/42", metrics.pullRequestUrl());

        assertEquals(4, metrics.llmUsage().callCount());
        assertEquals(2100L, metrics.llmUsage().totalTokens());
        assertEquals(55_000L, metrics.llmUsage().totalDurationMs());
        assertEquals(3, metrics.llmByAgent().size());
        AgentUsageSummary repairSummary = metrics.llmByAgent().get(1);
        assertEquals("AiRefactorAgent", repairSummary.agentName());
        assertEquals(2, repairSummary.callCount());
        assertEquals(900L, repairSummary.promptTokens());
        assertEquals(450L, repairSummary.completionTokens());
        assertEquals(1350L, repairSummary.totalTokens());
        assertEquals(33_500L, repairSummary.totalDurationMs());
    }

    @Test
    void handlesEscalatedCompileFailureRollbackAndMissingReview() {
        TestRunResult baseline = new TestRunResult(true, true, 7, 0, 41_000L, List.of(), List.of());
        TestRunResult after = new TestRunResult(
                false,
                false,
                0,
                0,
                22_000L,
                List.of(new CompilerError("SecurityConfig.java", 14, 9, "';' expected")),
                List.of()
        );
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.NEEDS_HUMAN_REVIEW,
                List.of(OrchestratorState.SCAN, OrchestratorState.NEEDS_HUMAN_REVIEW),
                null,
                baseline,
                null,
                after,
                2,
                null,
                null,
                List.of(new RepairIterationMetric(0, false, 1, 0, false)),
                true
        );

        MigrationMetrics metrics = new MetricsCollector().collect(
                "benchmark-repos/legacy-security-portal",
                null,
                report,
                null,
                "   "
        );

        assertEquals("N/A", metrics.detectedJavaVersion());
        assertEquals("N/A", metrics.workspacePath());
        assertEquals("7/7", metrics.before().passRateLabel());
        assertEquals("COMPILE_FAIL", metrics.after().passRateLabel());
        assertEquals(1, metrics.after().compilerErrorCount());
        assertTrue(metrics.rolledBack());
        assertFalse(metrics.reviewExecuted());
        assertFalse(metrics.reviewApproved());
        assertEquals("NOT_RUN", metrics.riskBadgeLabel());
        assertNull(metrics.pullRequestUrl());
        assertEquals(0, metrics.llmUsage().callCount());
        assertTrue(metrics.llmByAgent().isEmpty());
    }

    @Test
    void handlesUnavailableResultsAndProtectsImmutability() {
        MigrationRunReport report = new MigrationRunReport(
                OrchestratorState.NEEDS_HUMAN_REVIEW,
                List.of(),
                null,
                null,
                null,
                null,
                0,
                null,
                null
        );

        MigrationMetrics metrics = new MetricsCollector().collect("", null, report, null, null);

        assertEquals("N/A", metrics.repoTarget());
        assertFalse(metrics.before().available());
        assertEquals("N/A", metrics.before().passRateLabel());
        assertFalse(metrics.after().available());
        assertEquals("N/A", metrics.after().passRateLabel());
        assertThrows(UnsupportedOperationException.class, () -> metrics.openRewriteSteps().clear());
        assertThrows(UnsupportedOperationException.class, () -> metrics.llmByAgent().clear());
    }
}
