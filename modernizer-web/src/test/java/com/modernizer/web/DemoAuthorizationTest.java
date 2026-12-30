package com.modernizer.web;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoAuthorizationTest {
    static final String OWNER = "a".repeat(64), PARTNER = "b".repeat(64);
    static final MigrationJobs.Request REQUEST = new MigrationJobs.Request("spring-petclinic", "hybrid", 3);
    final MutableClock clock = new MutableClock();
    final DemoAuthorization auth = new DemoAuthorization(OWNER, PARTNER, clock);
    final MigrationJobs jobs = mock(MigrationJobs.class);

    @Test void failClosedAndOnlyOwnerControlsWindow() {
        assertFalse(auth.enabled());
        expect(403, () -> auth.issue(OWNER, REQUEST));
        expect(403, () -> auth.open(PARTNER, new DemoAuthorization.WindowRequest(120, 3)));
        expect(401, () -> auth.open("invalid", new DemoAuthorization.WindowRequest(120, 3)));
        assertThrows(IllegalArgumentException.class, () -> new DemoAuthorization(OWNER, OWNER));
        assertThrows(IllegalArgumentException.class, () -> new DemoAuthorization("weak", ""));
        expect(503, () -> new DemoAuthorization("", PARTNER).state(PARTNER));
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 3));
        assertTrue(auth.enabled());
        expect(403, () -> auth.disable(PARTNER));
        expect(403, () -> auth.delegate(PARTNER, new DemoAuthorization.WindowRequest(60, 1)));
        expect(403, () -> auth.revokeDelegation(PARTNER));
        expect(400, () -> auth.issue(OWNER, new MigrationJobs.Request("https://github.com/unknown/repo", "hybrid", 3)));
        verifyNoInteractions(jobs);
    }

    @Test void delegatedQuotaReservesRunsAndScopeIsExact() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 3));
        expect(403, () -> auth.issue(PARTNER, REQUEST));
        expect(400, () -> auth.delegate(OWNER, new DemoAuthorization.WindowRequest(121, 1)));
        auth.delegate(OWNER, new DemoAuthorization.WindowRequest(60, 2));
        var ownerGrant = auth.issue(OWNER, REQUEST);
        expect(409, () -> auth.issue(OWNER, REQUEST));
        var a = auth.issue(PARTNER, REQUEST);
        var b = auth.issue(PARTNER, REQUEST);
        expect(403, () -> auth.issue(PARTNER, REQUEST));
        expect(403, () -> auth.revoke(PARTNER, ownerGrant.grantId()));
        expect(403, () -> auth.redeem(a.token(), new MigrationJobs.Request("spring-petclinic", "llm-only", 3), jobs));
        expect(403, () -> auth.redeem(a.token(), new MigrationJobs.Request("spring-petclinic", "hybrid", 2), jobs));
        verifyNoInteractions(jobs);
        when(jobs.start(REQUEST)).thenReturn(snapshot());
        var started = auth.redeem(a.token(), REQUEST, jobs);
        assertEquals(2, auth.state(OWNER).remainingRuns());
        assertEquals(1, auth.state(PARTNER).delegatedRemaining());
        expect(401, () -> auth.redeem(a.token(), REQUEST, jobs));
        auth.revoke(PARTNER, b.grantId());
        assertNotNull(auth.issue(PARTNER, REQUEST));
        assertTrue(auth.audit(OWNER).stream().anyMatch(e -> "GRANT_REDEEMED".equals(e.action())));
        assertTrue(auth.audit(PARTNER).stream().allMatch(e -> e.actor().equals("CO_ADMIN")));
        assertFalse(auth.audit(OWNER).toString().contains(a.token()));
        assertFalse(auth.audit(OWNER).toString().contains(started.readToken()));
    }

    @Test void expirationRevocationKillSwitchAndReadScope() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(60, 4));
        auth.delegate(OWNER, new DemoAuthorization.WindowRequest(10, 2));
        var delegated = auth.issue(PARTNER, REQUEST);
        assertEquals(clock.instant().plusSeconds(600), delegated.expiresAt());
        var readGrant = auth.issue(OWNER, REQUEST);
        var revoke = auth.issue(OWNER, REQUEST);
        auth.revoke(OWNER, revoke.grantId());
        expect(401, () -> auth.redeem(revoke.token(), REQUEST, jobs));
        when(jobs.start(REQUEST)).thenReturn(snapshot());
        var started = auth.redeem(readGrant.token(), REQUEST, jobs);
        UUID jobId = started.job().id();
        auth.authorizeRead(started.readToken(), jobId);
        expect(401, () -> auth.authorizeRead(readGrant.token(), jobId));
        expect(401, () -> auth.authorizeRead(OWNER, jobId));
        expect(401, () -> auth.authorizeRead(started.readToken(), UUID.randomUUID()));
        clock.advance(Duration.ofMinutes(10));
        expect(401, () -> auth.redeem(delegated.token(), REQUEST, jobs));
        expect(403, () -> auth.issue(PARTNER, REQUEST));
        var expiring = auth.issue(OWNER, REQUEST);
        clock.advance(Duration.ofMinutes(15));
        expect(401, () -> auth.redeem(expiring.token(), REQUEST, jobs));
        var pending = auth.issue(OWNER, REQUEST);
        auth.disable(OWNER);
        expect(403, () -> auth.redeem(pending.token(), REQUEST, jobs));
        auth.authorizeRead(started.readToken(), jobId); // disable stops new jobs, not reading existing reports
        clock.advance(Duration.ofHours(2));
        expect(401, () -> auth.authorizeRead(started.readToken(), jobId));
    }

    @Test void revokingDelegationInvalidatesPreviouslyIssuedKeys() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 3));
        auth.delegate(OWNER, new DemoAuthorization.WindowRequest(60, 2));
        var grant = auth.issue(PARTNER, REQUEST);
        auth.revokeDelegation(OWNER);
        expect(401, () -> auth.redeem(grant.token(), REQUEST, jobs));
        expect(403, () -> auth.issue(PARTNER, REQUEST));
        assertEquals(3, auth.state(OWNER).remainingRuns());
        verifyNoInteractions(jobs);
    }

    @Test void conflictDoesNotSpendGrantAndParallelRedemptionAcceptsExactlyOnce() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 1));
        var grant = auth.issue(OWNER, REQUEST);
        when(jobs.start(REQUEST)).thenThrow(new RejectedExecutionException("busy")).thenReturn(snapshot());
        assertThrows(RejectedExecutionException.class, () -> auth.redeem(grant.token(), REQUEST, jobs));
        assertEquals(1, auth.state(OWNER).remainingRuns());
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) tasks.add(() -> {
                try { auth.redeem(grant.token(), REQUEST, jobs); return true; }
                catch (ResponseStatusException e) { assertEquals(401, e.getStatusCode().value()); return false; }
            });
            int accepted = 0;
            for (Future<Boolean> result : pool.invokeAll(tasks)) if (result.get()) accepted++;
            assertEquals(1, accepted);
        }
        assertEquals(0, auth.state(OWNER).remainingRuns());
        verify(jobs, times(2)).start(REQUEST);
    }

    @Test void restartAndWindowReplacementInvalidateOutstandingGrants() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 1));
        var old = auth.issue(OWNER, REQUEST);
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 1));
        expect(401, () -> auth.redeem(old.token(), REQUEST, jobs));
        var grant = auth.issue(OWNER, REQUEST);
        var fresh = new DemoAuthorization(OWNER, PARTNER, clock);
        expect(403, () -> fresh.redeem(grant.token(), REQUEST, jobs));
        clock.advance(Duration.ofHours(2));
        expect(403, () -> auth.redeem(grant.token(), REQUEST, jobs));
        verifyNoInteractions(jobs);
    }

    @Test void externalGrantBindsCanonicalRepositoryCommitModeAndRetries() throws Exception {
        auth.open(OWNER, new DemoAuthorization.WindowRequest(120, 2));
        auth.delegate(OWNER, new DemoAuthorization.WindowRequest(60, 1));
        var approved = ExternalRepositoryTest.external(ExternalRepositoryTest.URL, ExternalRepositoryTest.SHA);
        expect(400, () -> auth.issue(PARTNER, new MigrationJobs.Request(null, "hybrid", 0,
                "external", approved.repositoryUrl(), approved.commitSha())));
        var grant = auth.issue(PARTNER, approved);
        assertEquals(approved, grant.request());
        expect(403, () -> auth.redeem(grant.token(), REQUEST, jobs));
        expect(403, () -> auth.redeem(grant.token(), ExternalRepositoryTest.external(
                "https://github.com/example/different", ExternalRepositoryTest.SHA), jobs));
        expect(403, () -> auth.redeem(grant.token(), ExternalRepositoryTest.external(
                ExternalRepositoryTest.URL, "1".repeat(40)), jobs));
        expect(403, () -> auth.redeem(grant.token(), new MigrationJobs.Request(null, "llm-only", 3,
                "external", approved.repositoryUrl(), approved.commitSha()), jobs));
        expect(403, () -> auth.redeem(grant.token(), new MigrationJobs.Request(null, "openrewrite-only", 2,
                "external", approved.repositoryUrl(), approved.commitSha()), jobs));
        verifyNoInteractions(jobs);
        assertEquals(2, auth.state(OWNER).remainingRuns());
        assertEquals(1, auth.state(PARTNER).delegatedRemaining());
        // The actual external runner is deliberately unavailable at this checkpoint.
        when(jobs.start(approved)).thenThrow(new IllegalStateException("External execution is not available."));
        var equivalent = ExternalRepositoryTest.external("https://github.com/EXAMPLE/Legacy-App/",
                ExternalRepositoryTest.SHA.toUpperCase(Locale.ROOT));
        assertThrows(IllegalStateException.class, () -> auth.redeem(grant.token(), equivalent, jobs));
        assertEquals(2, auth.state(OWNER).remainingRuns());
        assertEquals(1, auth.state(PARTNER).delegatedReserved());
        assertTrue(auth.audit(OWNER).stream().anyMatch(e -> approved.auditRepository().equals(e.repository())));
        auth.revokeDelegation(OWNER);
        expect(401, () -> auth.redeem(grant.token(), approved, jobs));
    }

    private MigrationJobs.Snapshot snapshot() {
        return new MigrationJobs.Snapshot(UUID.randomUUID(), REQUEST.repository(), REQUEST.mode(), "QUEUED", "QUEUED",
                clock.instant(), null, List.of(), false);
    }

    private static void expect(int status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode().value());
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { throw new UnsupportedOperationException(); }
        @Override public Instant instant() { return now; }
    }
}
