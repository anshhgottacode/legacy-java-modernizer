package com.modernizer.agents.orchestrator;

/**
 * Lifecycle states of the Java modernization orchestration pipeline.
 */
public enum OrchestratorState {
    SCAN,
    BASELINE_TEST,
    PLAN,
    DETERMINISTIC_REFACTOR,
    TEST_LOOP,
    REVIEW,
    PR,
    COMPLETED,
    NEEDS_HUMAN_REVIEW
}
