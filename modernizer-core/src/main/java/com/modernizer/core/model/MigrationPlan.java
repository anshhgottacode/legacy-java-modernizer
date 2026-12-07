package com.modernizer.core.model;

import java.util.List;

/**
 * Ordered migration plan produced by the Migration Planner agent.
 */
public record MigrationPlan(
        List<MigrationStep> orderedSteps
) {
    public MigrationPlan {
        orderedSteps = orderedSteps == null ? List.of() : List.copyOf(orderedSteps);
    }
}
