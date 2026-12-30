package com.modernizer.cli.report;

import com.modernizer.agents.orchestrator.MigrationRunReport;
import com.modernizer.cli.report.MigrationMetrics.AgentUsageSummary;
import com.modernizer.cli.report.MigrationMetrics.PhaseMetrics;
import com.modernizer.cli.report.MigrationMetrics.PlanStepSummary;
import com.modernizer.core.metrics.LlmUsageTracker.LlmCallMetric;
import com.modernizer.core.metrics.LlmUsageTracker.LlmUsageSnapshot;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Transforms a {@link MigrationRunReport} and {@link LlmUsageSnapshot} into a
 * normalized {@link MigrationMetrics} view model ready for HTML or console reporting.
 */
public class MetricsCollector {

    private static final String BEFORE_LABEL = "Before (JDK 8)";
    private static final String AFTER_LABEL = "After (JDK 21)";

    private final Clock clock;

    public MetricsCollector() {
        this(Clock.systemUTC());
    }

    public MetricsCollector(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Collects metrics for a completed or escalated migration run.
     */
    public MigrationMetrics collect(
            String repoTarget,
            Path workspace,
            MigrationRunReport report,
            LlmUsageSnapshot llmUsage,
            String pullRequestUrl
    ) {
        Objects.requireNonNull(report, "report must not be null");

        MigrationManifest manifest = report.manifest();
        String detectedJava = manifest == null ? "N/A" : blankToNA(manifest.currentJavaVersion());
        String detectedBoot = manifest == null ? "N/A" : blankToNA(manifest.currentSpringBootVersion());
        int issuesDetected = manifest == null ? 0 : manifest.issues().size();

        PhaseMetrics before = toPhaseMetrics(BEFORE_LABEL, report.baselineResult());
        PhaseMetrics after = toPhaseMetrics(AFTER_LABEL, report.finalTestResult());

        List<PlanStepSummary> openRewriteSteps = new ArrayList<>();
        List<PlanStepSummary> aiRefactorSteps = new ArrayList<>();
        MigrationPlan plan = report.plan();
        if (plan != null) {
            for (MigrationStep step : plan.orderedSteps()) {
                PlanStepSummary summary = new PlanStepSummary(
                        step.order(),
                        step.title(),
                        step.strategy(),
                        step.targetRecipeOrPrompt()
                );
                if (step.strategy() == StepStrategy.OPENREWRITE_RECIPE) {
                    openRewriteSteps.add(summary);
                } else {
                    aiRefactorSteps.add(summary);
                }
            }
        }

        ReviewDecision decision = report.reviewDecision();
        boolean reviewExecuted = decision != null;
        boolean reviewApproved = reviewExecuted && decision.approved();

        LlmUsageSnapshot safeUsage = llmUsage == null ? LlmUsageSnapshot.empty() : llmUsage;
        List<AgentUsageSummary> byAgent = aggregateByAgent(safeUsage.calls());

        return new MigrationMetrics(
                blankToNA(repoTarget),
                workspace == null ? "N/A" : workspace.toString(),
                report.finalState(),
                Instant.now(clock),
                detectedJava,
                detectedBoot,
                issuesDetected,
                before,
                after,
                openRewriteSteps,
                aiRefactorSteps,
                report.repairAttempts(),
                report.rolledBack(),
                report.repairHistory(),
                reviewExecuted,
                reviewApproved,
                decision == null ? null : decision.riskLevel(),
                decision == null ? List.of() : decision.blockedReasons(),
                decision == null ? List.of() : decision.humanReviewWarnings(),
                safeUsage,
                byAgent,
                ("azure-openai".equals(System.getenv("SPRING_AI_MODEL_CHAT"))
                        ? "See provider billing" : MigrationMetrics.LOCAL_MODEL_COST),
                (pullRequestUrl == null || pullRequestUrl.isBlank()) ? null : pullRequestUrl.trim()
        );
    }

    private static PhaseMetrics toPhaseMetrics(String label, TestRunResult result) {
        if (result == null) {
            return PhaseMetrics.unavailable(label);
        }
        int passed = Math.max(0, result.totalTests() - result.failedTests());
        return new PhaseMetrics(
                label,
                true,
                result.compiled(),
                result.compilerErrors().size(),
                result.totalTests(),
                passed,
                result.failedTests(),
                Math.max(0L, result.buildDurationMs())
        );
    }

    private static List<AgentUsageSummary> aggregateByAgent(List<LlmCallMetric> calls) {
        Map<String, long[]> buckets = new LinkedHashMap<>();
        for (LlmCallMetric call : calls) {
            long[] stats = buckets.computeIfAbsent(call.agentName(), k -> new long[5]);
            stats[0] += 1;
            stats[1] += call.promptTokens();
            stats[2] += call.completionTokens();
            stats[3] += call.totalTokens();
            stats[4] += call.durationMs();
        }
        List<AgentUsageSummary> summaries = new ArrayList<>(buckets.size());
        for (Map.Entry<String, long[]> entry : buckets.entrySet()) {
            long[] stats = entry.getValue();
            summaries.add(new AgentUsageSummary(
                    entry.getKey(),
                    (int) stats[0],
                    stats[1],
                    stats[2],
                    stats[3],
                    stats[4]
            ));
        }
        return summaries;
    }

    private static String blankToNA(String value) {
        return (value == null || value.isBlank()) ? "N/A" : value.trim();
    }
}
