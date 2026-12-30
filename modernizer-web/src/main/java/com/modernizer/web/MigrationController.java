package com.modernizer.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

@RestController
@RequestMapping("/api")
public class MigrationController implements WebMvcConfigurer {
    private final MigrationJobs jobs;
    private final String token, origin;
    public MigrationController(MigrationJobs jobs, @Value("${modernizer.token}") String token,
                               @Value("${modernizer.origin}") String origin) {
        this.jobs = jobs; this.token = token; this.origin = origin;
    }

    @Override public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**").allowedOrigins(origin).allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type").maxAge(600);
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("ready", jobs.ready() && !token.isBlank(), "provider", "configured CLI",
                "scope", "bundled benchmarks");
    }

    @PostMapping("/jobs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MigrationJobs.Snapshot start(@RequestHeader(value = "Authorization", required = false) String auth,
                                         @RequestBody MigrationJobs.Request request) {
        authorize(auth);
        try { return jobs.start(request); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
        catch (RejectedExecutionException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage()); }
        catch (IllegalStateException | IOException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Runner unavailable."); }
    }

    @GetMapping("/jobs/{id}")
    public MigrationJobs.Snapshot status(@RequestHeader(value = "Authorization", required = false) String auth,
                                         @PathVariable UUID id) {
        authorize(auth);
        return jobs.get(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/jobs/{id}/report")
    public ResponseEntity<FileSystemResource> report(@RequestHeader(value = "Authorization", required = false) String auth,
                                                      @PathVariable UUID id) {
        authorize(auth);
        var path = jobs.report(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"migration-report.html\"")
                .header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore())
                .body(new FileSystemResource(path));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> error(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", Objects.requireNonNullElse(error.getReason(), error.getStatusCode().toString())));
    }

    private void authorize(String auth) {
        if (token.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Live access is disabled.");
        if (auth == null || !MessageDigest.isEqual(("Bearer " + token).getBytes(StandardCharsets.UTF_8),
                auth.getBytes(StandardCharsets.UTF_8))) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid demo access key.");
    }
}
