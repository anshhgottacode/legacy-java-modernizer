package com.modernizer.web;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRepositoryTest {
    static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    static final String URL = "https://github.com/example/legacy-app";

    static MigrationJobs.Request external(String url, String sha) {
        return new MigrationJobs.Request(null, "openrewrite-only", 0, "external", url, sha);
    }

    @Test void canonicalizesGithubIdentityAndCommit() {
        var request = external("https://github.com/Example/Legacy-App/", SHA.toUpperCase(java.util.Locale.ROOT));
        assertTrue(MigrationJobs.valid(request));
        assertEquals(external(URL, SHA), request);
        assertEquals(URL + "@" + SHA, request.auditRepository());
    }

    @Test void rejectsNonCanonicalDestinationsAndAmbiguousPaths() {
        for (String url : List.of(
                "http://github.com/example/legacy-app", "https://github.com.evil.test/example/legacy-app",
                "https://github.com@evil.test/example/legacy-app", "https://user@github.com/example/legacy-app",
                "https://github.com:443/example/legacy-app", "https://127.0.0.1/example/legacy-app",
                "https://169.254.169.254/example/legacy-app", "file:///etc/passwd",
                "git@github.com:example/legacy-app.git", "https://github.com/example/../legacy-app",
                "https://github.com/example/..", "https://github.com/example/.",
                "https://github.com/example/%2e%2e", "https://github.com/example/%2Flegacy-app",
                "https://github.com/example/legacy-app.git", "https://github.com/example/legacy-app/tree/main",
                "https://github.com/example/legacy-app?ref=main", "https://github.com/example/legacy-app#main",
                "https://github.com/example//legacy-app", "https://github.com/example/legacy-app ",
                "https://github.com/example/legacy-app\\evil", "https://github.com/example/legacy-app\n",
                "https://github.com/example/" + "x".repeat(101))) {
            assertFalse(MigrationJobs.valid(external(url, SHA)), url);
        }
        assertFalse(MigrationJobs.valid(external(null, SHA)));
    }

    @Test void requiresFullNonzeroCommitAndUnambiguousRequest() {
        for (String revision : List.of("main", "v1.0", SHA.substring(0, 7), SHA + "0",
                "0".repeat(40), "z".repeat(40), SHA + " ")) {
            assertFalse(MigrationJobs.valid(external(URL, revision)), revision);
        }
        assertFalse(MigrationJobs.valid(external(URL, null)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 3,
                "external", URL, SHA)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 3,
                "benchmark", URL, SHA)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 3,
                null, null, SHA)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request(null, "hybrid", 3, "other", URL, SHA)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request(null, "invalid", 3, "external", URL, SHA)));
        assertFalse(MigrationJobs.valid(new MigrationJobs.Request(null, "hybrid", 4, "external", URL, SHA)));
        assertTrue(MigrationJobs.valid(new MigrationJobs.Request("spring-petclinic", "hybrid", 3,
                null, null, null)));
    }
}
