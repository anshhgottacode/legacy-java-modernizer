package com.modernizer.git;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.StepStrategy;
import com.modernizer.core.model.TestRunResult;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opens formatted GitHub pull requests via Spring {@link RestClient}
 * ({@code POST /repos/{owner}/{repo}/pulls}).
 */
public class GitHubPrService {

    public static final String DEFAULT_API_BASE_URL = "https://api.github.com";
    private static final String GITHUB_API_VERSION = "2022-11-28";
    private static final String GITHUB_ACCEPT = "application/vnd.github+json";

    private static final Pattern HTTPS_REMOTE_PATTERN = Pattern.compile(
            "^https://github\\.com/([^/\\s]+)/([^/\\s]+?)(?:\\.git)?/?$"
    );
    private static final Pattern SSH_REMOTE_PATTERN = Pattern.compile(
            "^git@github\\.com:([^/\\s]+)/([^/\\s]+?)(?:\\.git)?$"
    );

    private final RestClient restClient;

    public GitHubPrService() {
        this(RestClient.builder().baseUrl(DEFAULT_API_BASE_URL).build());
    }

    public GitHubPrService(RestClient restClient) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
    }

    /**
     * Parses a GitHub HTTPS or SSH remote URL into {@code owner} and {@code repo}.
     */
    public static GitHubRepo parseRepository(String remoteUrl) {
        if (remoteUrl == null || remoteUrl.isBlank()) {
            throw new IllegalArgumentException("GitHub remote URL must not be blank");
        }
        String trimmed = remoteUrl.trim();
        Matcher https = HTTPS_REMOTE_PATTERN.matcher(trimmed);
        if (https.matches()) {
            return new GitHubRepo(https.group(1), https.group(2));
        }
        Matcher ssh = SSH_REMOTE_PATTERN.matcher(trimmed);
        if (ssh.matches()) {
            return new GitHubRepo(ssh.group(1), ssh.group(2));
        }
        throw new IllegalArgumentException("Unsupported GitHub repository URL: " + trimmed);
    }

    /**
     * Creates a GitHub pull request summarizing the migration run, reviewer verdict, and metrics.
     */
    public CreatedPullRequest createPullRequest(GitHubRepo target, PullRequestSummary summary, String githubToken) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(summary, "summary must not be null");
        if (githubToken == null || githubToken.isBlank()) {
            throw new IllegalArgumentException("GITHUB_TOKEN must not be blank when opening a pull request");
        }

        CreatePrRequest requestBody = new CreatePrRequest(
                summary.title(),
                summary.headBranch(),
                summary.baseBranch(),
                formatPullRequestBody(summary)
        );

        try {
            CreatedPullRequest created = restClient.post()
                    .uri("/repos/{owner}/{repo}/pulls", target.owner(), target.repo())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + githubToken.trim())
                    .header(HttpHeaders.ACCEPT, GITHUB_ACCEPT)
                    .header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(CreatedPullRequest.class);
            if (created == null || created.htmlUrl() == null || created.htmlUrl().isBlank()) {
                throw new GitWorkspaceException(
                        "GitHub PR API returned an empty response for " + target.owner() + "/" + target.repo()
                );
            }
            return created;
        } catch (RestClientResponseException e) {
            throw new GitWorkspaceException(
                    "GitHub PR creation failed with HTTP " + e.getStatusCode().value()
                            + " for " + target.owner() + "/" + target.repo()
                            + ": " + truncate(e.getResponseBodyAsString(), 400),
                    e
            );
        }
    }

    /**
     * Renders the Markdown PR body containing OpenRewrite vs AI repair summary,
     * {@link ReviewDecision} risk/warnings, and a before-vs-after metrics table.
     */
    public String formatPullRequestBody(PullRequestSummary summary) {
        Objects.requireNonNull(summary, "summary must not be null");

        List<MigrationStep> steps = summary.plan() == null ? List.of() : summary.plan().orderedSteps();
        List<MigrationStep> openRewriteSteps = steps.stream()
                .filter(s -> s.strategy() == StepStrategy.OPENREWRITE_RECIPE)
                .toList();
        List<MigrationStep> aiSteps = steps.stream()
                .filter(s -> s.strategy() == StepStrategy.AI_SEMANTIC_REFACTOR)
                .toList();

        StringBuilder md = new StringBuilder();
        md.append("## Automated Modernization Summary\n\n");
        md.append("### Refactor Breakdown (OpenRewrite vs Ollama AI)\n");
        md.append("- **OpenRewrite deterministic steps:** ").append(openRewriteSteps.size()).append('\n');
        for (MigrationStep step : openRewriteSteps) {
            md.append("  - ").append(step.title()).append(" (`").append(step.targetRecipeOrPrompt()).append("`)\n");
        }
        md.append("- **AI semantic refactor steps:** ").append(aiSteps.size()).append('\n');
        for (MigrationStep step : aiSteps) {
            md.append("  - ").append(step.title()).append('\n');
        }
        md.append("- **AI self-repair attempts:** ").append(summary.repairAttempts()).append('\n');
        if (summary.rolledBack()) {
            md.append("- **Rollback triggered:** Yes (reverted to last stable checkpoint after consecutive regressions)\n");
        }

        md.append("\n### Reviewer Verdict\n");
        ReviewDecision decision = summary.reviewDecision();
        if (decision == null) {
            md.append("- **Status:** Pending / Not Run\n");
        } else {
            md.append("- **Approved:** ").append(decision.approved() ? "Yes" : "No").append('\n');
            md.append("- **Risk Level:** `").append(decision.riskLevel()).append("`\n");
            appendListSection(md, "Blocked Reasons", decision.blockedReasons());
            appendListSection(md, "Human Review Warnings", decision.humanReviewWarnings());
        }

        md.append("\n### Before vs After Metrics\n");
        md.append("| Metric | Before (JDK 8) | After (JDK 21) |\n");
        md.append("|---|---|---|\n");
        md.append("| Compilation | ").append(formatCompile(summary.baselineResult()))
                .append(" | ").append(formatCompile(summary.finalResult())).append(" |\n");
        md.append("| Compiler Errors | ").append(formatCompilerErrors(summary.baselineResult()))
                .append(" | ").append(formatCompilerErrors(summary.finalResult())).append(" |\n");
        md.append("| Tests Passed | ").append(formatTests(summary.baselineResult()))
                .append(" | ").append(formatTests(summary.finalResult())).append(" |\n");
        md.append("| Build Duration | ").append(formatDuration(summary.baselineResult()))
                .append(" | ").append(formatDuration(summary.finalResult())).append(" |\n");

        md.append("\n---\n_Generated by Legacy Java Modernizer._\n");
        return md.toString();
    }

    private static void appendListSection(StringBuilder md, String label, List<String> items) {
        if (items.isEmpty()) {
            md.append("- **").append(label).append(":** None\n");
            return;
        }
        md.append("- **").append(label).append(":**\n");
        for (String item : items) {
            md.append("  - ").append(item).append('\n');
        }
    }

    private static String formatCompile(TestRunResult result) {
        return result == null ? "N/A" : (result.compiled() ? "Pass" : "Fail");
    }

    private static String formatCompilerErrors(TestRunResult result) {
        return result == null ? "N/A" : String.valueOf(result.compilerErrors().size());
    }

    private static String formatTests(TestRunResult result) {
        if (result == null) {
            return "N/A";
        }
        int passed = Math.max(0, result.totalTests() - result.failedTests());
        return passed + "/" + result.totalTests();
    }

    private static String formatDuration(TestRunResult result) {
        return result == null ? "N/A" : result.buildDurationMs() + " ms";
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.isBlank()) {
            return "<empty body>";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen) + "...";
    }

    public record GitHubRepo(String owner, String repo) {
        public GitHubRepo {
            if (owner == null || owner.isBlank() || repo == null || repo.isBlank()) {
                throw new IllegalArgumentException("owner and repo must not be blank");
            }
        }
    }

    public record PullRequestSummary(
            String title,
            String baseBranch,
            String headBranch,
            MigrationPlan plan,
            TestRunResult baselineResult,
            TestRunResult finalResult,
            int repairAttempts,
            ReviewDecision reviewDecision,
            boolean rolledBack
    ) {
    }

    public record CreatedPullRequest(
            int number,
            @JsonProperty("html_url") String htmlUrl,
            String state
    ) {
    }

    private record CreatePrRequest(
            String title,
            String head,
            String base,
            String body
    ) {
    }
}
