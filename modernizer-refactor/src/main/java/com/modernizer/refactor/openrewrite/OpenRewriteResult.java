package com.modernizer.refactor.openrewrite;

import java.util.List;

/**
 * Outcome of executing OpenRewrite recipes against a target repository via Maven Invoker.
 */
public record OpenRewriteResult(
        boolean success,
        int exitCode,
        List<String> appliedRecipes,
        long durationMs,
        String logOutput
) {
    public OpenRewriteResult {
        appliedRecipes = appliedRecipes == null ? List.of() : List.copyOf(appliedRecipes);
        logOutput = logOutput == null ? "" : logOutput;
    }
}
