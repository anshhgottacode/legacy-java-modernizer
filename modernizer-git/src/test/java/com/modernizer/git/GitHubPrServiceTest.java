package com.modernizer.git;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import com.modernizer.git.GitHubPrService.CreatedPullRequest;
import com.modernizer.git.GitHubPrService.GitHubRepo;
import com.modernizer.git.GitHubPrService.PullRequestSummary;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GitHubPrServiceTest {

    @Test
    void parsesHttpsAndSshGitHubUrls() {
        assertEquals(new GitHubRepo("acme", "legacy-app"),
                GitHubPrService.parseRepository("https://github.com/acme/legacy-app"));
        assertEquals(new GitHubRepo("acme", "legacy-app"),
                GitHubPrService.parseRepository("https://github.com/acme/legacy-app.git"));
        assertEquals(new GitHubRepo("acme", "legacy-app"),
                GitHubPrService.parseRepository("https://github.com/acme/legacy-app/"));
        assertEquals(new GitHubRepo("acme", "legacy-app"),
                GitHubPrService.parseRepository("git@github.com:acme/legacy-app.git"));

        assertThrows(IllegalArgumentException.class,
                () -> GitHubPrService.parseRepository("https://gitlab.com/acme/legacy-app.git"));
        assertThrows(IllegalArgumentException.class,
                () -> GitHubPrService.parseRepository("   "));
    }

    @Test
    void createsFormattedPullRequestViaRestClient() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GitHubPrService.DEFAULT_API_BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitHubPrService service = new GitHubPrService(builder.build());

        ObjectMapper mapper = new ObjectMapper();
        server.expect(request -> {
                    MockClientHttpRequest mockRequest = (MockClientHttpRequest) request;
                    assertEquals("https://api.github.com/repos/acme/legacy-app/pulls", mockRequest.getURI().toString());
                    assertEquals(HttpMethod.POST, mockRequest.getMethod());
                    assertEquals("Bearer ghp_test_token", mockRequest.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                    assertEquals("application/vnd.github+json", mockRequest.getHeaders().getFirst(HttpHeaders.ACCEPT));
                    assertEquals("2022-11-28", mockRequest.getHeaders().getFirst("X-GitHub-Api-Version"));
                    assertEquals(MediaType.APPLICATION_JSON, mockRequest.getHeaders().getContentType());

                    JsonNode json = mapper.readTree(mockRequest.getBodyAsString());
                    assertEquals("chore: modernize to Java 21 / Spring Boot 3.x", json.get("title").asText());
                    assertEquals("ai-modernize/java21-sb3", json.get("head").asText());
                    assertEquals("main", json.get("base").asText());
                    String body = json.get("body").asText();
                    assertTrue(body.contains("UpgradeToJava21"));
                    assertTrue(body.contains("SecurityFilterChain"));
                    assertTrue(body.contains("`MEDIUM`"));
                    assertTrue(body.contains("| Tests Passed | 5/5 | 5/5 |"));
                })
                .andRespond(withSuccess(
                        """
                        {"number":42,"html_url":"https://github.com/acme/legacy-app/pull/42","state":"open"}
                        """,
                        MediaType.APPLICATION_JSON
                ));

        CreatedPullRequest created = service.createPullRequest(
                new GitHubRepo("acme", "legacy-app"),
                sampleSummary(false),
                "ghp_test_token"
        );

        server.verify();
        assertEquals(42, created.number());
        assertEquals("https://github.com/acme/legacy-app/pull/42", created.htmlUrl());
        assertEquals("open", created.state());
    }

    @Test
    void rejectsBlankTokenBeforeCallingGitHub() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GitHubPrService.DEFAULT_API_BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitHubPrService service = new GitHubPrService(builder.build());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createPullRequest(new GitHubRepo("acme", "legacy-app"), sampleSummary(false), "   ")
        );
        server.verify();
    }

    @Test
    void wrapsHttpFailureWithoutLeakingToken() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GitHubPrService.DEFAULT_API_BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitHubPrService service = new GitHubPrService(builder.build());

        server.expect(request -> {
                    assertEquals("https://api.github.com/repos/acme/legacy-app/pulls", request.getURI().toString());
                    assertEquals(HttpMethod.POST, request.getMethod());
                })
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"Validation Failed\"}"));

        GitWorkspaceException ex = assertThrows(
                GitWorkspaceException.class,
                () -> service.createPullRequest(
                        new GitHubRepo("acme", "legacy-app"),
                        sampleSummary(true),
                        "super-secret-token"
                )
        );
        server.verify();
        assertTrue(ex.getMessage().contains("422"));
        assertTrue(ex.getMessage().contains("Validation Failed"));
        assertFalse(ex.getMessage().contains("super-secret-token"));
    }

    @Test
    void formatsPullRequestBodySafelyWhenOptionalFieldsAreNull() {
        GitHubPrService service = new GitHubPrService();
        PullRequestSummary minimal = new PullRequestSummary(
                "title",
                "main",
                "ai-modernize/java21-sb3",
                null,
                null,
                null,
                0,
                null,
                true
        );

        String body = service.formatPullRequestBody(minimal);
        assertTrue(body.contains("OpenRewrite deterministic steps:** 0"));
        assertTrue(body.contains("AI semantic refactor steps:** 0"));
        assertTrue(body.contains("Rollback triggered:** Yes"));
        assertTrue(body.contains("Pending / Not Run"));
        assertTrue(body.contains("| Compilation | N/A | N/A |"));
    }

    private static PullRequestSummary sampleSummary(boolean rolledBack) {
        MigrationPlan plan = new MigrationPlan(List.of(
                new MigrationStep(1, "Upgrade Java", StepStrategy.OPENREWRITE_RECIPE,
                        "org.openrewrite.java.migrate.UpgradeToJava21", List.of("pom.xml")),
                new MigrationStep(2, "Migrate SecurityFilterChain", StepStrategy.AI_SEMANTIC_REFACTOR,
                        "Migrate WebSecurityConfigurerAdapter", List.of("src/main/java/SecurityConfig.java"))
        ));
        TestRunResult baseline = new TestRunResult(
                true, true, 5, 0, 1200L, List.of(), List.of()
        );
        TestRunResult after = new TestRunResult(
                true, true, 5, 0, 1500L, List.of(), List.of()
        );
        // Include a baseline error example if needed; verify 0 -> 0 renders cleanly.
        ReviewDecision decision = new ReviewDecision(
                true,
                RiskLevel.MEDIUM,
                List.of(),
                List.of("CSRF remained disabled as in baseline.")
        );
        return new PullRequestSummary(
                "chore: modernize to Java 21 / Spring Boot 3.x",
                "main",
                "ai-modernize/java21-sb3",
                plan,
                baseline,
                after,
                2,
                decision,
                rolledBack
        );
    }
}
