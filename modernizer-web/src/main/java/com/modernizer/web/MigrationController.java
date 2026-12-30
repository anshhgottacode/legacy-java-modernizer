package com.modernizer.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.*;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

@RestController
@RequestMapping("/api")
public class MigrationController implements WebMvcConfigurer {
    private final MigrationJobs jobs;
    private final DemoAuthorization authorization;
    private final String origin;

    public MigrationController(MigrationJobs jobs, DemoAuthorization authorization,
                               @Value("${modernizer.origin}") String origin) {
        this.jobs = jobs; this.authorization = authorization; this.origin = origin;
    }

    @Override public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**").allowedOrigins(origin).allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type").maxAge(600);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return noStore(Map.of("ready", jobs.ready() && authorization.enabled(), "provider", "configured CLI",
                "scope", jobs.externalReady() ? "bundled benchmarks and pinned public repositories" : "bundled benchmarks", "externalReady", jobs.externalReady()));
    }

    @PostMapping("/jobs")
    public ResponseEntity<DemoAuthorization.StartedJob> start(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                @RequestBody MigrationJobs.Request request) {
        try {
            return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                    .body(authorization.redeem(bearer(auth), request, jobs));
        }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
        catch (RejectedExecutionException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage()); }
        catch (IllegalStateException | IOException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Runner unavailable."); }
    }

    @GetMapping("/jobs/{id}")
    public ResponseEntity<MigrationJobs.Snapshot> status(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable UUID id) {
        authorization.authorizeRead(bearer(auth), id);
        return noStore(jobs.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }

    @GetMapping("/jobs/{id}/report")
    public ResponseEntity<FileSystemResource> report(@RequestHeader(value = "Authorization", required = false) String auth,
                                                      @PathVariable UUID id) {
        authorization.authorizeRead(bearer(auth), id);
        var path = jobs.report(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"migration-report.html\"")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore())
                .body(new FileSystemResource(path));
    }

    @GetMapping("/jobs/{id}/artifacts/{kind}")
    public ResponseEntity<FileSystemResource> artifact(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable UUID id, @PathVariable String kind) {
        authorization.authorizeRead(bearer(auth),id);
        String name = switch (kind) {
            case "source" -> ExternalArtifacts.SOURCE;
            case "changes" -> ExternalArtifacts.CHANGES;
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        var path = jobs.artifact(id,name).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+"\"")
                .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore())
                .body(new FileSystemResource(path));
    }

    @GetMapping("/admin/state")
    public ResponseEntity<DemoAuthorization.AccessState> state(@RequestHeader(value = "Authorization", required = false) String auth) {
        return noStore(authorization.state(bearer(auth)));
    }

    @PostMapping("/admin/window")
    public ResponseEntity<DemoAuthorization.AccessState> open(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                @RequestBody DemoAuthorization.WindowRequest request) {
        return noStore(authorization.open(bearer(auth), request));
    }

    @PostMapping("/admin/delegation")
    public ResponseEntity<DemoAuthorization.AccessState> delegate(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                    @RequestBody DemoAuthorization.WindowRequest request) {
        return noStore(authorization.delegate(bearer(auth), request));
    }

    @PostMapping("/admin/delegation/revoke")
    public ResponseEntity<DemoAuthorization.AccessState> revokeDelegation(@RequestHeader(value = "Authorization", required = false) String auth) {
        return noStore(authorization.revokeDelegation(bearer(auth)));
    }

    @PostMapping("/admin/disable")
    public ResponseEntity<DemoAuthorization.AccessState> disable(@RequestHeader(value = "Authorization", required = false) String auth) {
        return noStore(authorization.disable(bearer(auth)));
    }

    @PostMapping("/admin/grants")
    public ResponseEntity<DemoAuthorization.IssuedGrant> issue(@RequestHeader(value = "Authorization", required = false) String auth,
                                                                 @RequestBody MigrationJobs.Request request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(authorization.issue(bearer(auth), request));
    }

    @PostMapping("/admin/grants/{id}/revoke")
    public ResponseEntity<Void> revoke(@RequestHeader(value = "Authorization", required = false) String auth, @PathVariable UUID id) {
        authorization.revoke(bearer(auth), id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/admin/audit")
    public ResponseEntity<List<DemoAuthorization.AuditEvent>> audit(@RequestHeader(value = "Authorization", required = false) String auth) {
        return noStore(authorization.audit(bearer(auth)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> error(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", Objects.requireNonNullElse(error.getReason(), error.getStatusCode().toString())));
    }

    private static String bearer(String auth) {
        return auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : null;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
