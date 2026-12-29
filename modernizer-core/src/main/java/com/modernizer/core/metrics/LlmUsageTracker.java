package com.modernizer.core.metrics;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe accumulator capturing per-call token usage and inference latency
 * from local LLM calls across {@code modernizer-refactor} and {@code modernizer-agents}.
 */
public final class LlmUsageTracker {

    private final List<LlmCallMetric> calls = new ArrayList<>();

    /**
     * Records one LLM call. Negative token counts or durations are clamped to {@code 0}.
     * When {@code totalTokens} is {@code 0}, it defaults to {@code promptTokens + completionTokens}.
     */
    public synchronized void record(
            String agentName,
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            long durationMs
    ) {
        int safePrompt = Math.max(0, promptTokens);
        int safeCompletion = Math.max(0, completionTokens);
        int safeTotal = totalTokens > 0 ? totalTokens : safePrompt + safeCompletion;
        long safeDuration = Math.max(0, durationMs);
        String safeAgent = (agentName == null || agentName.isBlank()) ? "unknown" : agentName.trim();
        String safeModel = (model == null || model.isBlank()) ? "unknown" : model.trim();
        calls.add(new LlmCallMetric(safeAgent, safeModel, safePrompt, safeCompletion, safeTotal, safeDuration));
    }

    /**
     * Returns an immutable aggregate snapshot of all recorded calls so far.
     */
    public synchronized LlmUsageSnapshot snapshot() {
        long prompt = 0;
        long completion = 0;
        long total = 0;
        long duration = 0;
        for (LlmCallMetric call : calls) {
            prompt += call.promptTokens();
            completion += call.completionTokens();
            total += call.totalTokens();
            duration += call.durationMs();
        }
        return new LlmUsageSnapshot(calls.size(), prompt, completion, total, duration, List.copyOf(calls));
    }

    /**
     * Clears all recorded calls. Call before starting a new migration run when reusing a context.
     */
    public synchronized void reset() {
        calls.clear();
    }

    /**
     * Metrics captured from a single LLM inference call.
     */
    public record LlmCallMetric(
            String agentName,
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            long durationMs
    ) {
    }

    /**
     * Immutable aggregate view of LLM usage across a migration run.
     */
    public record LlmUsageSnapshot(
            int callCount,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            long totalDurationMs,
            List<LlmCallMetric> calls
    ) {
        public LlmUsageSnapshot {
            calls = calls == null ? List.of() : List.copyOf(calls);
        }

        public static LlmUsageSnapshot empty() {
            return new LlmUsageSnapshot(0, 0, 0, 0, 0, List.of());
        }
    }
}
