package com.modernizer.core.metrics;

import com.modernizer.core.metrics.LlmUsageTracker.LlmUsageSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmUsageTrackerTest {

    @Test
    void aggregatesCallsAndDefaultsTotalTokensAndLabels() {
        LlmUsageTracker tracker = new LlmUsageTracker();

        tracker.record("MigrationPlannerAgent", "qwen2.5-coder:7b", 120, 45, 0, 1500);
        tracker.record("  ", null, -5, 30, 50, -10);

        LlmUsageSnapshot snapshot = tracker.snapshot();
        assertEquals(2, snapshot.callCount());
        assertEquals(120, snapshot.promptTokens());
        assertEquals(75, snapshot.completionTokens());
        assertEquals(215, snapshot.totalTokens());
        assertEquals(1500, snapshot.totalDurationMs());

        assertEquals("MigrationPlannerAgent", snapshot.calls().get(0).agentName());
        assertEquals("qwen2.5-coder:7b", snapshot.calls().get(0).model());
        assertEquals(165, snapshot.calls().get(0).totalTokens());

        assertEquals("unknown", snapshot.calls().get(1).agentName());
        assertEquals("unknown", snapshot.calls().get(1).model());
        assertEquals(0, snapshot.calls().get(1).promptTokens());
        assertEquals(0, snapshot.calls().get(1).durationMs());
    }

    @Test
    void returnsImmutableSnapshotAndClearsOnReset() {
        LlmUsageTracker tracker = new LlmUsageTracker();
        tracker.record("AiRefactorAgent", "qwen2.5-coder:7b", 200, 100, 300, 900);

        LlmUsageSnapshot beforeReset = tracker.snapshot();
        tracker.reset();
        LlmUsageSnapshot afterReset = tracker.snapshot();

        assertEquals(1, beforeReset.callCount());
        assertThrows(UnsupportedOperationException.class, () -> beforeReset.calls().clear());
        assertEquals(0, afterReset.callCount());
        assertEquals(0, afterReset.totalTokens());
        assertTrue(afterReset.calls().isEmpty());
    }
}
