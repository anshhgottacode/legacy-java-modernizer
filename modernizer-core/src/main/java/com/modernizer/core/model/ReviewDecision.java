package com.modernizer.core.model;

import java.util.List;

/**
 * Final safety and anti-cheat verdict produced by the Reviewer agent.
 */
public record ReviewDecision(
        boolean approved,
        RiskLevel riskLevel,
        List<String> blockedReasons,
        List<String> humanReviewWarnings
) {
    public ReviewDecision {
        blockedReasons = blockedReasons == null ? List.of() : List.copyOf(blockedReasons);
        humanReviewWarnings = humanReviewWarnings == null ? List.of() : List.copyOf(humanReviewWarnings);
    }
}
