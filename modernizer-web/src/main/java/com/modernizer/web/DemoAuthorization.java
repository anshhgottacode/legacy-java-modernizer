package com.modernizer.web;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.logging.Logger;

/** Single-instance, in-memory authorization. A process restart always closes execution. */
@Service
public class DemoAuthorization {
    enum Role { OWNER, CO_ADMIN }
    private static final Duration GRANT_TTL = Duration.ofMinutes(15);
    private static final Duration READ_TTL = Duration.ofHours(2);
    private static final int MAX_WINDOW_MINUTES = 480, MAX_RUNS = 20, MAX_AUDIT = 500;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger LOG = Logger.getLogger(DemoAuthorization.class.getName());
    private final Clock clock;
    private final byte[] owner, partner;
    private Instant closesAt = Instant.EPOCH, delegatedUntil = Instant.EPOCH;
    private int remaining, delegatedRemaining;
    private final Map<UUID, Grant> grants = new LinkedHashMap<>();
    private final Map<UUID, ReadAccess> reads = new LinkedHashMap<>();
    private final Deque<AuditEvent> audit = new ArrayDeque<>();

    @Autowired
    public DemoAuthorization(@Value("${modernizer.owner-token:}") String owner,
                             @Value("${modernizer.co-admin-token:}") String partner) {
        this(owner, partner, Clock.systemUTC());
    }

    DemoAuthorization(String owner, String partner, Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        this.owner = configuredDigest(owner);
        this.partner = configuredDigest(partner);
        if (this.owner != null && this.partner != null && MessageDigest.isEqual(this.owner, this.partner))
            throw new IllegalArgumentException("Owner and co-admin credentials must be distinct.");
    }

    public record WindowRequest(int minutes, int maxRuns) {}
    public record AccessState(String role, boolean executionEnabled, Instant closesAt, int remainingRuns,
                              int reservedRuns, Instant delegatedUntil, int delegatedRemaining,
                              int delegatedReserved) {}
    public record IssuedGrant(UUID grantId, String token, Instant expiresAt, MigrationJobs.Request request) {
        @Override public String toString() { return "IssuedGrant[grantId=" + grantId + ", token=REDACTED]"; }
    }
    public record StartedJob(MigrationJobs.Snapshot job, String readToken, Instant readExpiresAt) {
        @Override public String toString() { return "StartedJob[jobId=" + job.id() + ", readToken=REDACTED]"; }
    }
    public record AuditEvent(Instant at, String actor, String action, UUID grantId, UUID jobId, String repository) {}
    private record Grant(UUID id, byte[] digest, Role issuer, Instant expiresAt, MigrationJobs.Request request) {}
    private record ReadAccess(byte[] digest, Instant expiresAt) {}

    private static boolean validSecret(String value) { return value != null && value.matches("[0-9a-f]{64}"); }

    private static byte[] configuredDigest(String value) {
        if (value == null || value.isBlank()) return null;
        if (!validSecret(value)) throw new IllegalArgumentException("Admin credentials must be 64 lowercase hexadecimal characters.");
        return digest(value);
    }

    private static byte[] digest(String value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    private static String secret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private Role admin(String key) {
        if (owner == null) throw denied(HttpStatus.SERVICE_UNAVAILABLE, "Owner access is not configured.");
        if (!validSecret(key)) throw denied(HttpStatus.UNAUTHORIZED, "Invalid administrator credential.");
        byte[] hash = digest(key);
        if (MessageDigest.isEqual(owner, hash)) return Role.OWNER;
        if (partner != null && MessageDigest.isEqual(partner, hash)) return Role.CO_ADMIN;
        throw denied(HttpStatus.UNAUTHORIZED, "Invalid administrator credential.");
    }

    private Role owner(String key) {
        Role role = admin(key);
        if (role != Role.OWNER) throw denied(HttpStatus.FORBIDDEN, "Owner permission required.");
        return role;
    }

    public synchronized boolean enabled() {
        return owner != null && clock.instant().isBefore(closesAt);
    }

    private void requireEnabled() {
        if (!enabled()) throw denied(HttpStatus.FORBIDDEN, "Live execution is disabled or its window expired.");
    }

    private static void validateWindow(WindowRequest request) {
        if (request == null || request.minutes() < 1 || request.minutes() > MAX_WINDOW_MINUTES
                || request.maxRuns() < 1 || request.maxRuns() > MAX_RUNS)
            throw denied(HttpStatus.BAD_REQUEST, "Choose 1–480 minutes and 1–20 runs.");
    }

    public synchronized AccessState open(String key, WindowRequest request) {
        Role role = owner(key);
        validateWindow(request);
        grants.clear();
        delegatedRemaining = 0;
        delegatedUntil = Instant.EPOCH;
        closesAt = clock.instant().plus(Duration.ofMinutes(request.minutes()));
        remaining = request.maxRuns();
        event(role, "WINDOW_OPENED", null, null, null);
        return state(role);
    }

    public synchronized AccessState delegate(String key, WindowRequest request) {
        Role role = owner(key);
        requireEnabled();
        validateWindow(request);
        if (partner == null) throw denied(HttpStatus.CONFLICT, "Co-admin credential is not configured.");
        prune();
        Instant until = clock.instant().plus(Duration.ofMinutes(request.minutes()));
        int ownerReserved = (int) grants.values().stream().filter(g -> g.issuer() == Role.OWNER).count();
        if (until.isAfter(closesAt) || request.maxRuns() > remaining - ownerReserved)
            throw denied(HttpStatus.BAD_REQUEST, "Delegation must fit within the owner window and unreserved run allowance.");
        grants.values().removeIf(g -> g.issuer() == Role.CO_ADMIN);
        delegatedUntil = until;
        delegatedRemaining = request.maxRuns();
        event(role, "DELEGATION_GRANTED", null, null, null);
        return state(role);
    }

    public synchronized AccessState revokeDelegation(String key) {
        Role role = owner(key);
        grants.values().removeIf(g -> g.issuer() == Role.CO_ADMIN);
        delegatedUntil = Instant.EPOCH;
        delegatedRemaining = 0;
        event(role, "DELEGATION_REVOKED", null, null, null);
        return state(role);
    }

    public synchronized AccessState disable(String key) {
        Role role = owner(key);
        closesAt = delegatedUntil = Instant.EPOCH;
        remaining = delegatedRemaining = 0;
        grants.clear();
        event(role, "EXECUTION_DISABLED", null, null, null);
        return state(role);
    }

    public synchronized AccessState state(String key) { return state(admin(key)); }

    private AccessState state(Role role) {
        prune();
        int delegatedReserved = (int) grants.values().stream().filter(g -> g.issuer() == Role.CO_ADMIN).count();
        boolean live = enabled();
        boolean delegated = live && clock.instant().isBefore(delegatedUntil);
        return new AccessState(role.name(), live, closesAt, live ? remaining : 0, grants.size(),
                delegatedUntil, delegated ? delegatedRemaining : 0, delegatedReserved);
    }

    public synchronized IssuedGrant issue(String key, MigrationJobs.Request request) {
        Role role = admin(key);
        requireEnabled();
        if (!MigrationJobs.valid(request)) throw denied(HttpStatus.BAD_REQUEST, "Choose a valid repository scope, mode and 0–3 retries.");
        if (request.isExternal() && (!"openrewrite-only".equals(request.mode()) || request.maxRetries()!=0))
            throw denied(HttpStatus.BAD_REQUEST, "External grants require OpenRewrite-only and zero AI retries.");
        prune();
        Instant now = clock.instant();
        int partnerReserved = (int) grants.values().stream().filter(g -> g.issuer() == Role.CO_ADMIN).count();
        if (role == Role.CO_ADMIN && (!now.isBefore(delegatedUntil) || partnerReserved >= delegatedRemaining))
            throw denied(HttpStatus.FORBIDDEN, "Co-admin execution allowance exhausted or expired.");
        if (grants.size() >= remaining) throw denied(HttpStatus.CONFLICT, "All remaining executions are reserved or used.");
        // Reserve the unused delegated budget for the co-admin, even before guest keys are issued.
        if (role == Role.OWNER && now.isBefore(delegatedUntil)
                && grants.size() - partnerReserved >= remaining - delegatedRemaining)
            throw denied(HttpStatus.CONFLICT, "Remaining executions are reserved for the co-admin.");
        Instant expires = min(now.plus(GRANT_TTL), closesAt);
        if (role == Role.CO_ADMIN) expires = min(expires, delegatedUntil);
        String token = secret();
        UUID id = UUID.randomUUID();
        grants.put(id, new Grant(id, digest(token), role, expires, request));
        event(role, "GRANT_ISSUED", id, null, request.auditRepository());
        return new IssuedGrant(id, token, expires, request);
    }

    public synchronized void revoke(String key, UUID id) {
        Role role = admin(key);
        prune();
        Grant grant = grants.get(id);
        if (grant == null) throw denied(HttpStatus.NOT_FOUND, "Grant is unavailable.");
        if (role != Role.OWNER && grant.issuer() != role) throw denied(HttpStatus.FORBIDDEN, "Cannot revoke another administrator's grant.");
        grants.remove(id);
        event(role, "GRANT_REVOKED", id, null, grant.request().auditRepository());
    }

    /** Hold the same lock across validation, acceptance and consumption; a rejected job does not spend a run. */
    public synchronized StartedJob redeem(String key, MigrationJobs.Request request, MigrationJobs jobs) throws IOException {
        requireEnabled();
        prune();
        if (!validSecret(key)) throw denied(HttpStatus.UNAUTHORIZED, "Invalid or expired migration key.");
        byte[] hash = digest(key);
        Grant grant = grants.values().stream().filter(g -> MessageDigest.isEqual(g.digest(), hash)).findFirst()
                .orElseThrow(() -> denied(HttpStatus.UNAUTHORIZED, "Invalid, expired or used migration key."));
        if (!grant.request().equals(request))
            throw denied(HttpStatus.FORBIDDEN, "This key authorizes a different repository, commit, mode or retry count.");
        if (remaining <= 0 || (grant.issuer() == Role.CO_ADMIN
                && (!clock.instant().isBefore(delegatedUntil) || delegatedRemaining <= 0)))
            throw denied(HttpStatus.FORBIDDEN, "Execution allowance exhausted or expired.");
        String readToken = secret();
        byte[] readDigest = digest(readToken);
        MigrationJobs.Snapshot job = jobs.start(request);
        grants.remove(grant.id());
        remaining--;
        if (grant.issuer() == Role.CO_ADMIN) delegatedRemaining--;
        Instant readExpiry = clock.instant().plus(READ_TTL);
        while (reads.size() >= MigrationJobs.MAX_JOBS) reads.remove(reads.keySet().iterator().next());
        reads.put(job.id(), new ReadAccess(readDigest, readExpiry));
        event(grant.issuer(), "GRANT_REDEEMED", grant.id(), job.id(), request.auditRepository());
        return new StartedJob(job, readToken, readExpiry);
    }

    public synchronized void authorizeRead(String key, UUID id) {
        prune();
        ReadAccess access = reads.get(id);
        if (access == null || !validSecret(key) || !MessageDigest.isEqual(access.digest(), digest(key)))
            throw denied(HttpStatus.UNAUTHORIZED, "Invalid or expired job access key.");
    }

    public synchronized List<AuditEvent> audit(String key) {
        Role role = admin(key);
        return audit.stream().filter(e -> role == Role.OWNER || e.actor().equals(role.name())).toList();
    }

    private void prune() {
        Instant now = clock.instant();
        grants.values().removeIf(g -> !now.isBefore(g.expiresAt()));
        reads.values().removeIf(r -> !now.isBefore(r.expiresAt()));
    }

    private void event(Role role, String action, UUID grantId, UUID jobId, String repo) {
        AuditEvent event = new AuditEvent(clock.instant(), role.name(), action, grantId, jobId, repo);
        if (audit.size() >= MAX_AUDIT) audit.removeFirst();
        audit.addLast(event);
        LOG.info(event.toString());
    }

    private static Instant min(Instant a, Instant b) { return a.isBefore(b) ? a : b; }

    private static ResponseStatusException denied(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
