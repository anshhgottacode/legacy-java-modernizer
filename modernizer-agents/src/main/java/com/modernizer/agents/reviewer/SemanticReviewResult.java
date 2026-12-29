package com.modernizer.agents.reviewer;

import com.modernizer.core.model.RiskLevel;

import java.util.List;

/**
 * Structured output of {@link SemanticDiffReviewer} for high-risk migration diffs.
 */
public record SemanticReviewResult(
        RiskLevel riskLevel,
        List<String> blockingRegressions,
        List<String> warnings
) {
    public SemanticReviewResult {
        riskLevel = riskLevel == null ? RiskLevel.MEDIUM : riskLevel;
        blockingRegressions = blockingRegressions == null ? List.of() : List.copyOf(blockingRegressions);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static SemanticReviewResult clean() {
        return new SemanticReviewResult(RiskLevel.LOW, List.of(), List.of());
    }
}
