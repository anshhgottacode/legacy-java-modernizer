package com.modernizer.cli.report;

import com.modernizer.agents.orchestrator.OrchestratorState;
import com.modernizer.agents.orchestrator.RepairIterationMetric;
import com.modernizer.core.metrics.LlmUsageTracker.LlmUsageSnapshot;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;

import java.time.Instant;
import java.util.List;

/**
 * Immutable view model aggregating Before (JDK 8) vs After (JDK 21) build metrics,
 * refactoring breakdown, self-healing telemetry, review risk, and local LLM usage.
 */
public record MigrationMetrics(
        String repoTarget,
        String workspacePath,
        OrchestratorState finalState,
        Instant generatedAt,
        String detectedJavaVersion,
        String detectedSpringBootVersion,
        int issuesDetected,
        PhaseMetrics before,
        PhaseMetrics after,
        List<PlanStepSummary> openRewriteSteps,
        List<PlanStepSummary> aiRefactorSteps,
        int repairAttempts,
        boolean rolledBack,
        List<RepairIterationMetric> repairHistory,
        boolean reviewExecuted,
        boolean reviewApproved,
        RiskLevel riskLevel,
        List<String> blockedReasons,
        List<String> warnings,
        LlmUsageSnapshot llmUsage,
        List<AgentUsageSummary> llmByAgent,
        String estimatedCostUsd,
        String pullRequestUrl
) {
    public static final String LOCAL_MODEL_COST = "$0.00";

    public MigrationMetrics {
        openRewriteSteps = openRewriteSteps == null ? List.of() : List.copyOf(openRewriteSteps);
        aiRefactorSteps = aiRefactorSteps == null ? List.of() : List.copyOf(aiRefactorSteps);
        repairHistory = repairHistory == null ? List.of() : List.copyOf(repairHistory);
        blockedReasons = blockedReasons == null ? List.of() : List.copyOf(blockedReasons);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        llmUsage = llmUsage == null ? LlmUsageSnapshot.empty() : llmUsage;
        llmByAgent = llmByAgent == null ? List.of() : List.copyOf(llmByAgent);
        estimatedCostUsd = (estimatedCostUsd == null || estimatedCostUsd.isBlank())
                ? LOCAL_MODEL_COST
                : estimatedCostUsd;
    }

    /**
     * Normalized label for color-coded HTML risk badges.
     */
    public String riskBadgeLabel() {
        return riskLevel == null ? "NOT_RUN" : riskLevel.name();
    }

    /**
     * Build and test summary for either the baseline (JDK 8) or post-migration (JDK 21) phase.
     */
    public record PhaseMetrics(
            String label,
            boolean available,
            boolean compiled,
            int compilerErrorCount,
            int totalTests,
            int passedTests,
            int failedTests,
            long buildDurationMs
    ) {
        public static PhaseMetrics unavailable(String label) {
            return new PhaseMetrics(label, false, false, 0, 0, 0, 0, 0L);
        }

        public String passRateLabel() {
            if (!available) {
                return "N/A";
            }
            if (!compiled) {
                return "COMPILE_FAIL";
            }
            return passedTests + "/" + totalTests;
        }
    }

    /**
     * Concise plan step entry separating deterministic OpenRewrite recipes from AI refactors.
     */
    public record PlanStepSummary(
            int order,
            String title,
            StepStrategy strategy,
            String targetRecipeOrPrompt
    ) {
    }

    /**
     * Aggregated local LLM token usage and latency for one agent role.
     */
    public record AgentUsageSummary(
            String agentName,
            int callCount,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            long totalDurationMs
    ) {
    }
}
