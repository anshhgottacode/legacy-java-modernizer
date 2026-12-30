package com.modernizer.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit opt-in GitHub acquisition; this test never runs Maven on the downloaded source. */
@EnabledIfSystemProperty(named = "modernizer.live.acquisition", matches = "true")
class ExternalAcquisitionLiveTest {
    @TempDir Path parent;

    @Test void downloadsAndVerifiesPublicPinnedRepository() throws Exception {
        String url = System.getProperty("modernizer.external.url", "https://github.com/spring-projects/spring-petclinic");
        String sha = System.getProperty("modernizer.external.sha");
        var request = new MigrationJobs.Request(null, "openrewrite-only", 0, "external", url, sha);
        assertTrue(MigrationJobs.valid(request), "Provide a full approved commit SHA.");
        Path downloaded;
        try (var source = new ExternalRepositoryAcquirer().acquire(request, parent)) {
            downloaded = source.directory();
            assertTrue(Files.isRegularFile(downloaded.resolve("pom.xml")));
            assertFalse(Files.exists(downloaded.resolve(".git")));
        }
        assertFalse(Files.exists(downloaded));
    }
}
