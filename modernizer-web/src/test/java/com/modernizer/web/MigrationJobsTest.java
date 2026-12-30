package com.modernizer.web;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MigrationJobsTest {
    @Test void validatesLegacyBenchmarkFormatAndBoundedRetries() {
        assertTrue(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 3)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("../../etc", "hybrid", 3)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("https://github.com/unknown/repo", "hybrid", 3)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 4)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request(null, "hybrid", 3)));
    }
    @Test void tracksRealEventsAndBoundsLogs() {
        var job = new MigrationJobs.Job(UUID.randomUUID(), new MigrationJobs.Request("spring-petclinic", "hybrid", 3), Path.of("."));
        for (int i=0; i<500; i++) job.append("test " + i);
        job.append("INFO Stage REVIEW started");
        job.append("Migration state: NEEDS_HUMAN_REVIEW | workspace=/tmp/test");
        assertEquals("REVIEW", job.snapshot().stage());
        assertEquals("NEEDS_HUMAN_REVIEW", job.outcome);
        assertEquals(400, job.snapshot().logs().size());
    }
}
