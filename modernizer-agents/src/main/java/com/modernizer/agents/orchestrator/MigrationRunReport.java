package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.TestRunResult;

import java.util.List;

/**
 * Immutable summary of a single {@link MigrationOrchestratorService} execution.
 */
public record MigrationRunReport(
        OrchestratorState finalState,
        List<OrchestratorState> stateHistory,
        MigrationManifest manifest,
        TestRunResult baselineResult,
        MigrationPlan plan,
        TestRunResult finalTestResult,
        int repairAttempts,
        ReviewDecision reviewDecision,
        String pullRequestReference
) {
    public MigrationRunReport {
        stateHistory = stateHistory == null ? List.of() : List.copyOf(stateHistory);
    }
}
