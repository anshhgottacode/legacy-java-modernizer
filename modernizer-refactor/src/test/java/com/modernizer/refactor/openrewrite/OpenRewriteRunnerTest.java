package com.modernizer.refactor.openrewrite;

import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.MigrationStep;
import com.modernizer.core.model.StepStrategy;
import org.apache.maven.shared.invoker.InvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.Invoker;
import org.apache.maven.shared.utils.cli.CommandLineException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenRewriteRunnerTest {

    @Test
    void extractsOpenRewriteRecipesFromPlanWithFallbackToDefaults() {
        MigrationPlan mixedPlan = new MigrationPlan(List.of(
                new MigrationStep(
                        1,
                        "Upgrade Spring Boot",
                        StepStrategy.OPENREWRITE_RECIPE,
                        OpenRewriteRunner.RECIPE_UPGRADE_SPRING_BOOT_3_4,
                        List.of("pom.xml")
                ),
                new MigrationStep(
                        2,
                        "Upgrade Java 21",
                        StepStrategy.OPENREWRITE_RECIPE,
                        OpenRewriteRunner.RECIPE_UPGRADE_TO_JAVA_21,
                        List.of("pom.xml")
                ),
                new MigrationStep(
                        3,
                        "Rewrite SecurityConfig",
                        StepStrategy.AI_SEMANTIC_REFACTOR,
                        "Replace WebSecurityConfigurerAdapter",
                        List.of("SecurityConfig.java")
                )
        ));

        assertEquals(
                List.of(
                        OpenRewriteRunner.RECIPE_UPGRADE_SPRING_BOOT_3_4,
                        OpenRewriteRunner.RECIPE_UPGRADE_TO_JAVA_21
                ),
                OpenRewriteRunner.extractOpenRewriteRecipes(mixedPlan)
        );

        MigrationPlan proseOnlyPlan = new MigrationPlan(List.of(
                new MigrationStep(1, "Upgrade manually", StepStrategy.OPENREWRITE_RECIPE, "Upgrade to Boot 3", List.of("pom.xml"))
        ));
        assertEquals(OpenRewriteRunner.DEFAULT_RECIPES, OpenRewriteRunner.extractOpenRewriteRecipes(proseOnlyPlan));
    }

    @Test
    void resolvesRecipeCoordinatesAndBuildsMavenInvokerRequest(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        AtomicReference<InvocationRequest> captured = new AtomicReference<>();

        Invoker stubInvoker = stubInvoker(0, captured, "[INFO] Changes have been made to pom.xml");
        OpenRewriteRunner runner = new OpenRewriteRunner(stubInvoker, Path.of("mvn"));

        OpenRewriteResult result = runner.runDefaultRecipes(tempDir);

        assertTrue(result.success());
        assertEquals(0, result.exitCode());
        assertEquals(OpenRewriteRunner.DEFAULT_RECIPES, result.appliedRecipes());
        assertTrue(result.logOutput().contains("Changes have been made to pom.xml"));

        InvocationRequest request = captured.get();
        assertTrue(request.isBatchMode());
        assertEquals(tempDir.toAbsolutePath().normalize().toFile(), request.getBaseDirectory());
        assertEquals(List.of(OpenRewriteRunner.REWRITE_PLUGIN_GOAL), request.getArgs());
        assertEquals(
                String.join(",", OpenRewriteRunner.DEFAULT_RECIPES),
                request.getProperties().getProperty("rewrite.activeRecipes")
        );
        assertEquals(
                "org.openrewrite.recipe:rewrite-migrate-java:RELEASE,org.openrewrite.recipe:rewrite-spring:RELEASE",
                request.getProperties().getProperty("rewrite.recipeArtifactCoordinates")
        );
        String envJavaHome = System.getenv("JAVA_HOME");
        if (envJavaHome == null || envJavaHome.isBlank()) {
            assertEquals(Path.of(System.getProperty("java.home")).toFile(), request.getJavaHome());
        }
    }

    @Test
    void returnsFailureResultOnNonZeroExitCodeAndValidatesInputs(@TempDir Path tempDir) throws IOException {
        OpenRewriteRunner runner = new OpenRewriteRunner(
                stubInvoker(1, new AtomicReference<>(), "[ERROR] Failed to execute rewrite:run"),
                Path.of("mvn")
        );

        assertThrows(IllegalArgumentException.class, () -> runner.runDefaultRecipes(tempDir));
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        assertThrows(IllegalArgumentException.class, () -> runner.runRecipes(tempDir, List.of()));

        OpenRewriteResult failure = runner.runDefaultRecipes(tempDir);
        assertFalse(failure.success());
        assertEquals(1, failure.exitCode());
        assertTrue(failure.logOutput().contains("Failed to execute rewrite:run"));
    }

    @Test
    void fallsBackToRunNoForkWhenForkedPreCompileFails(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        java.util.List<String> goalsInvoked = new java.util.ArrayList<>();

        Invoker stubInvoker = new org.apache.maven.shared.invoker.DefaultInvoker() {
            @Override
            public InvocationResult execute(InvocationRequest request) {
                goalsInvoked.addAll(request.getArgs());
                boolean firstAttempt = goalsInvoked.size() == 1;
                try {
                    request.getOutputHandler(null).consumeLine(
                            firstAttempt ? "[ERROR] COMPILATION ERROR :" : "[INFO] BUILD SUCCESS"
                    );
                } catch (IOException ex) {
                    throw new IllegalStateException(ex);
                }
                int exit = firstAttempt ? 1 : 0;
                return new InvocationResult() {
                    @Override
                    public CommandLineException getExecutionException() {
                        return null;
                    }

                    @Override
                    public int getExitCode() {
                        return exit;
                    }
                };
            }
        };

        OpenRewriteRunner runner = new OpenRewriteRunner(stubInvoker, Path.of("mvn"));
        OpenRewriteResult result = runner.runDefaultRecipes(tempDir);

        assertTrue(result.success());
        assertEquals(0, result.exitCode());
        assertEquals(
                List.of(OpenRewriteRunner.REWRITE_PLUGIN_GOAL, OpenRewriteRunner.REWRITE_PLUGIN_NO_FORK_GOAL),
                goalsInvoked
        );
        assertTrue(result.logOutput().contains(OpenRewriteRunner.REWRITE_PLUGIN_NO_FORK_GOAL));
    }

    @Test
    void resolvesMavenExecutableFromPathWhenHomeIsUnset(@TempDir Path tempDir) throws IOException {
        Path binDir = Files.createDirectory(tempDir.resolve("bin"));
        Path mvnCmd = Files.createFile(binDir.resolve("mvn.cmd"));

        assertEquals(mvnCmd, OpenRewriteRunner.resolveFromPath(binDir.toString(), true).orElseThrow());
    }

    @Test
    void executesOpenRewriteLiveOnIsolatedBenchmarkRepoWhenEnabled(@TempDir Path tempDir) throws IOException {
        Assumptions.assumeTrue(
                Boolean.getBoolean("modernizer.live.openrewrite"),
                "Skipping live OpenRewrite Maven Invoker test (enable with -Dmodernizer.live.openrewrite=true)"
        );

        Path isolatedRepo = tempDir.resolve("legacy-employee-crud");
        copyDirectory(resolveBenchmarkRepo(), isolatedRepo);

        OpenRewriteRunner runner = new OpenRewriteRunner();
        OpenRewriteResult result = runner.runDefaultRecipes(isolatedRepo);

        assertTrue(result.success(), "OpenRewrite run failed:\n" + result.logOutput());
        String updatedPom = Files.readString(isolatedRepo.resolve("pom.xml"));
        assertTrue(updatedPom.contains("3.4."));
        assertTrue(updatedPom.contains("<java.version>21</java.version>"));
    }

    private static Invoker stubInvoker(
            int exitCode,
            AtomicReference<InvocationRequest> captured,
            String logLine
    ) {
        DefaultInvocationRequestAccessorInvoker invoker = new DefaultInvocationRequestAccessorInvoker(
                exitCode, captured, logLine
        );
        return invoker;
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        return Files.isDirectory(fromRoot) ? fromRoot : Path.of("../benchmark-repos/legacy-employee-crud");
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        try (var stream = Files.walk(source)) {
            for (Path path : stream.toList()) {
                Path relative = source.relativize(path);
                if (relative.startsWith("target")) {
                    continue;
                }
                Path destination = target.resolve(relative);
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(path, destination);
                }
            }
        }
    }

    private static final class DefaultInvocationRequestAccessorInvoker extends org.apache.maven.shared.invoker.DefaultInvoker {
        private final int exitCode;
        private final AtomicReference<InvocationRequest> captured;
        private final String logLine;

        private DefaultInvocationRequestAccessorInvoker(
                int exitCode,
                AtomicReference<InvocationRequest> captured,
                String logLine
        ) {
            this.exitCode = exitCode;
            this.captured = captured;
            this.logLine = logLine;
        }

        @Override
        public InvocationResult execute(InvocationRequest request) {
            captured.set(request);
            try {
                request.getOutputHandler(null).consumeLine(logLine);
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
            return new InvocationResult() {
                @Override
                public CommandLineException getExecutionException() {
                    return null;
                }

                @Override
                public int getExitCode() {
                    return exitCode;
                }
            };
        }
    }
}
