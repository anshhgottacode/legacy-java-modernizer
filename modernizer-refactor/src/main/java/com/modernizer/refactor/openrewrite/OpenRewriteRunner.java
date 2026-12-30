package com.modernizer.refactor.openrewrite;

import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.StepStrategy;
import org.apache.maven.shared.invoker.DefaultInvocationRequest;
import org.apache.maven.shared.invoker.DefaultInvoker;
import org.apache.maven.shared.invoker.InvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.Invoker;
import org.apache.maven.shared.invoker.MavenInvocationException;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Executes deterministic OpenRewrite refactoring recipes on a target repository
 * out-of-process using Apache {@link Invoker}, avoiding classpath collisions with
 * the orchestrator's Spring Boot / Spring AI runtime.
 */
public final class OpenRewriteRunner {

    public static final String REWRITE_PLUGIN_GOAL = "org.openrewrite.maven:rewrite-maven-plugin:run";
    public static final String REWRITE_PLUGIN_NO_FORK_GOAL = "org.openrewrite.maven:rewrite-maven-plugin:runNoFork";
    public static final String RECIPE_UPGRADE_TO_JAVA_21 = "org.openrewrite.java.migrate.UpgradeToJava21";
    public static final String RECIPE_UPGRADE_SPRING_BOOT_3_4 =
            "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_4";
    public static final List<String> DEFAULT_RECIPES = List.of(
            RECIPE_UPGRADE_TO_JAVA_21,
            RECIPE_UPGRADE_SPRING_BOOT_3_4
    );

    private static final Pattern RECIPE_FQN_PATTERN =
            Pattern.compile("^[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+$");

    private static final Map<String, String> RECIPE_COORDINATES_BY_PREFIX = Map.of(
            "org.openrewrite.java.migrate.", "org.openrewrite.recipe:rewrite-migrate-java:RELEASE",
            "org.openrewrite.java.spring.", "org.openrewrite.recipe:rewrite-spring:RELEASE",
            "org.openrewrite.java.testing.", "org.openrewrite.recipe:rewrite-testing-frameworks:RELEASE"
    );

    private final Invoker invoker;
    private final Path explicitMavenExecutable;

    public OpenRewriteRunner() {
        this(new DefaultInvoker(), null);
    }

    /** Use an operator-supplied Maven executable, bypassing repository wrappers. */
    public OpenRewriteRunner(Path mavenExecutable) {
        this(new DefaultInvoker(), Objects.requireNonNull(mavenExecutable));
    }

    OpenRewriteRunner(Invoker invoker, Path explicitMavenExecutable) {
        this.invoker = Objects.requireNonNull(invoker, "invoker must not be null");
        this.explicitMavenExecutable = explicitMavenExecutable;
    }

    /**
     * Runs the baseline Java 21 and Spring Boot 3.4 OpenRewrite recipes on {@code repoPath}.
     */
    public OpenRewriteResult runDefaultRecipes(Path repoPath) {
        return runRecipes(repoPath, DEFAULT_RECIPES);
    }

    /**
     * Extracts deterministic {@link StepStrategy#OPENREWRITE_RECIPE} steps from {@code plan}
     * and executes them against {@code repoPath}, falling back to {@link #DEFAULT_RECIPES}
     * when the plan contains no valid OpenRewrite recipe names.
     */
    public OpenRewriteResult applyPlan(Path repoPath, MigrationPlan plan) {
        Objects.requireNonNull(plan, "plan must not be null");
        List<String> recipes = extractOpenRewriteRecipes(plan);
        return runRecipes(repoPath, recipes);
    }

    /**
     * Runs the specified OpenRewrite recipe FQNs against {@code repoPath} via Maven Invoker.
     */
    public OpenRewriteResult runRecipes(Path repoPath, List<String> recipes) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Objects.requireNonNull(recipes, "recipes must not be null");
        if (recipes.isEmpty()) {
            throw new IllegalArgumentException("recipes must not be empty");
        }

        Path normalizedRepo = repoPath.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRepo)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + normalizedRepo);
        }
        if (!Files.isRegularFile(normalizedRepo.resolve("pom.xml"))) {
            throw new IllegalArgumentException("No pom.xml found in repository: " + normalizedRepo);
        }

        List<String> cleanRecipes = sanitizeRecipes(recipes);
        StringBuilder logBuffer = new StringBuilder();
        InvocationRequest request = buildInvocationRequest(
                normalizedRepo, cleanRecipes, REWRITE_PLUGIN_GOAL, logBuffer
        );

        long startNanos = System.nanoTime();
        try {
            InvocationResult result = invoker.execute(request);
            int exitCode = result.getExitCode();
            if (result.getExecutionException() != null) {
                throw new IllegalStateException(
                        "Maven Invoker execution failed for " + normalizedRepo,
                        result.getExecutionException()
                );
            }
            // Repos using JDK-8-only APIs (e.g. sun.misc.BASE64*, bundled javax.xml.bind) fail
            // rewrite:run's forked compile on a JDK 21 host; retry with runNoFork so recipes still execute.
            if (exitCode != 0 && isPreCompileFailure(logBuffer.toString())) {
                logBuffer.append(System.lineSeparator())
                        .append("[INFO] Retrying OpenRewrite with ")
                        .append(REWRITE_PLUGIN_NO_FORK_GOAL)
                        .append(" after pre-recipe compilation failure.")
                        .append(System.lineSeparator());
                InvocationRequest noForkRequest = buildInvocationRequest(
                        normalizedRepo, cleanRecipes, REWRITE_PLUGIN_NO_FORK_GOAL, logBuffer
                );
                result = invoker.execute(noForkRequest);
                exitCode = result.getExitCode();
                if (result.getExecutionException() != null) {
                    throw new IllegalStateException(
                            "Maven Invoker execution failed for " + normalizedRepo,
                            result.getExecutionException()
                    );
                }
            }
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            return new OpenRewriteResult(exitCode == 0, exitCode, cleanRecipes, durationMs, logBuffer.toString());
        } catch (MavenInvocationException ex) {
            throw new IllegalStateException("Failed to invoke OpenRewrite on " + normalizedRepo, ex);
        }
    }

    private static boolean isPreCompileFailure(String log) {
        return log.contains("COMPILATION ERROR") && !log.contains("Running recipe(s)...");
    }

    static List<String> extractOpenRewriteRecipes(MigrationPlan plan) {
        Set<String> recipes = new LinkedHashSet<>();
        for (MigrationStep step : plan.orderedSteps()) {
            if (step.strategy() != StepStrategy.OPENREWRITE_RECIPE || step.targetRecipeOrPrompt() == null) {
                continue;
            }
            for (String token : step.targetRecipeOrPrompt().split(",")) {
                String candidate = token.trim();
                if (RECIPE_FQN_PATTERN.matcher(candidate).matches()) {
                    recipes.add(candidate);
                }
            }
        }
        return recipes.isEmpty() ? DEFAULT_RECIPES : List.copyOf(recipes);
    }

    static List<String> resolveArtifactCoordinates(List<String> recipes) {
        Set<String> coordinates = new LinkedHashSet<>();
        for (String recipe : recipes) {
            for (Map.Entry<String, String> entry : RECIPE_COORDINATES_BY_PREFIX.entrySet()) {
                if (recipe.startsWith(entry.getKey())) {
                    coordinates.add(entry.getValue());
                }
            }
        }
        return List.copyOf(coordinates);
    }

    InvocationRequest buildInvocationRequest(Path normalizedRepo, List<String> recipes, StringBuilder logBuffer) {
        return buildInvocationRequest(normalizedRepo, recipes, REWRITE_PLUGIN_GOAL, logBuffer);
    }

    InvocationRequest buildInvocationRequest(
            Path normalizedRepo,
            List<String> recipes,
            String goal,
            StringBuilder logBuffer
    ) {
        InvocationRequest request = new DefaultInvocationRequest();
        request.setBaseDirectory(normalizedRepo.toFile());
        request.setBatchMode(true);
        request.addArg(goal);

        Properties properties = new Properties();
        properties.setProperty("rewrite.activeRecipes", String.join(",", recipes));
        List<String> coordinates = resolveArtifactCoordinates(recipes);
        if (!coordinates.isEmpty()) {
            properties.setProperty("rewrite.recipeArtifactCoordinates", String.join(",", coordinates));
        }
        request.setProperties(properties);

        request.setOutputHandler(line -> appendLine(logBuffer, line));
        request.setErrorHandler(line -> appendLine(logBuffer, line));

        resolveMavenExecutable(normalizedRepo).ifPresent(exec -> request.setMavenExecutable(exec.toFile()));
        // Target repos with mvnw.cmd require JAVA_HOME; fall back to the running JVM home when unset.
        String envJavaHome = System.getenv("JAVA_HOME");
        String runtimeJavaHome = System.getProperty("java.home");
        if ((envJavaHome == null || envJavaHome.isBlank()) && runtimeJavaHome != null && !runtimeJavaHome.isBlank()) {
            Path javaHomePath = Path.of(runtimeJavaHome.trim());
            if (Files.isDirectory(javaHomePath)) {
                request.setJavaHome(javaHomePath.toFile());
            }
        }
        return request;
    }

    Optional<Path> resolveMavenExecutable(Path repoRoot) {
        if (explicitMavenExecutable != null) {
            return Optional.of(explicitMavenExecutable);
        }

        boolean windows = isWindows();
        String wrapperName = windows ? "mvnw.cmd" : "mvnw";
        Path wrapper = repoRoot.resolve(wrapperName);
        if (Files.isRegularFile(wrapper)) {
            return Optional.of(wrapper);
        }

        Optional<Path> fromEnv = resolveFromMavenHome(System.getProperty("maven.home"), windows)
                .or(() -> resolveFromMavenHome(System.getenv("MAVEN_HOME"), windows))
                .or(() -> resolveFromMavenHome(System.getenv("M2_HOME"), windows));
        if (fromEnv.isPresent()) {
            return fromEnv;
        }

        return resolveFromPath(System.getenv("PATH"), windows);
    }

    private static Optional<Path> resolveFromMavenHome(String mavenHome, boolean windows) {
        if (mavenHome == null || mavenHome.isBlank()) {
            return Optional.empty();
        }
        List<String> candidates = windows ? List.of("mvn.cmd", "mvn.bat", "mvn") : List.of("mvn");
        Path binDir = Path.of(mavenHome.trim(), "bin");
        for (String candidate : candidates) {
            Path exec = binDir.resolve(candidate);
            if (Files.isRegularFile(exec)) {
                return Optional.of(exec);
            }
        }
        return Optional.empty();
    }

    static Optional<Path> resolveFromPath(String pathEnv, boolean windows) {
        if (pathEnv == null || pathEnv.isBlank()) {
            return Optional.empty();
        }
        List<String> candidates = windows ? List.of("mvn.cmd", "mvn.bat", "mvn") : List.of("mvn");
        for (String dirEntry : pathEnv.split(Pattern.quote(File.pathSeparator))) {
            if (dirEntry.isBlank()) {
                continue;
            }
            Path dir = Path.of(dirEntry.trim());
            for (String candidate : candidates) {
                Path exec = dir.resolve(candidate);
                if (Files.isRegularFile(exec)) {
                    return Optional.of(exec);
                }
            }
        }
        return Optional.empty();
    }

    private static List<String> sanitizeRecipes(List<String> recipes) {
        List<String> sanitized = new ArrayList<>(recipes.size());
        for (String recipe : recipes) {
            if (recipe == null || recipe.isBlank()) {
                throw new IllegalArgumentException("Recipe name must not be blank");
            }
            sanitized.add(recipe.trim());
        }
        return List.copyOf(sanitized);
    }

    private static void appendLine(StringBuilder logBuffer, String line) {
        synchronized (logBuffer) {
            logBuffer.append(line).append(System.lineSeparator());
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
