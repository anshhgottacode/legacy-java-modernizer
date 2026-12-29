package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestRunResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministically injects well-known Maven dependencies removed from JDK 11+
 * (currently Jakarta XML Binding / JAXB) into {@code pom.xml} when compiler errors
 * report them missing, without asking a local 7B model to rewrite the full POM.
 */
final class PomDependencyInjector {

    static final String JAXB_API_ARTIFACT_ID = "jakarta.xml.bind-api";
    static final String JAXB_RUNTIME_ARTIFACT_ID = "jaxb-runtime";

    private static final Pattern DEPENDENCY_MANAGEMENT_BLOCK =
            Pattern.compile("<dependencyManagement\\b[^>]*>.*?</dependencyManagement>", Pattern.DOTALL);
    private static final Pattern CLOSING_DEPENDENCIES_TAG =
            Pattern.compile("([ \\t]*)</dependencies>");
    private static final Pattern CLOSING_PROJECT_TAG =
            Pattern.compile("([ \\t]*)</project>");

    private PomDependencyInjector() {
    }

    /**
     * Inspects {@code testRunResult} compiler errors and injects any missing JDK-removed
     * dependencies into {@code repoRoot/pom.xml}. Returns the artifact IDs actually added.
     */
    static List<String> injectMissingDependencies(Path repoRoot, TestRunResult testRunResult) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        if (testRunResult == null || testRunResult.compilerErrors().isEmpty()) {
            return List.of();
        }
        if (!needsJaxbDependencies(testRunResult.compilerErrors())) {
            return List.of();
        }

        Path pomPath = repoRoot.resolve("pom.xml");
        if (!Files.isRegularFile(pomPath)) {
            return List.of();
        }

        String original = readUtf8(pomPath);
        String lineSep = original.contains("\r\n") ? "\r\n" : "\n";

        List<String> addedArtifacts = new ArrayList<>();
        StringBuilder blocks = new StringBuilder();

        if (!containsArtifactId(original, JAXB_API_ARTIFACT_ID)) {
            blocks.append(dependencyBlock("jakarta.xml.bind", JAXB_API_ARTIFACT_ID, null, lineSep));
            addedArtifacts.add(JAXB_API_ARTIFACT_ID);
        }
        if (!containsArtifactId(original, JAXB_RUNTIME_ARTIFACT_ID)) {
            blocks.append(dependencyBlock("org.glassfish.jaxb", JAXB_RUNTIME_ARTIFACT_ID, "runtime", lineSep));
            addedArtifacts.add(JAXB_RUNTIME_ARTIFACT_ID);
        }

        if (addedArtifacts.isEmpty()) {
            return List.of();
        }

        String updated = insertDependencyBlocks(original, blocks.toString(), lineSep);
        if (updated.equals(original)) {
            return List.of();
        }

        writeUtf8(pomPath, updated);
        return List.copyOf(addedArtifacts);
    }

    private static boolean needsJaxbDependencies(List<CompilerError> errors) {
        for (CompilerError error : errors) {
            String message = error.message();
            if (message == null || message.isBlank()) {
                continue;
            }
            String lower = message.toLowerCase(Locale.ROOT);
            if (lower.contains("jakarta.xml.bind") || lower.contains("javax.xml.bind")) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsArtifactId(String pomXml, String artifactId) {
        Pattern pattern = Pattern.compile("<artifactId>\\s*" + Pattern.quote(artifactId) + "\\s*</artifactId>");
        return pattern.matcher(pomXml).find();
    }

    private static String dependencyBlock(String groupId, String artifactId, String scope, String lineSep) {
        StringBuilder sb = new StringBuilder();
        sb.append("        <dependency>").append(lineSep);
        sb.append("            <groupId>").append(groupId).append("</groupId>").append(lineSep);
        sb.append("            <artifactId>").append(artifactId).append("</artifactId>").append(lineSep);
        if (scope != null && !scope.isBlank()) {
            sb.append("            <scope>").append(scope).append("</scope>").append(lineSep);
        }
        sb.append("        </dependency>").append(lineSep);
        return sb.toString();
    }

    private static String insertDependencyBlocks(String pomXml, String blocks, String lineSep) {
        int insertIndex = findProjectDependenciesCloseIndex(pomXml);
        if (insertIndex >= 0) {
            String prefix = pomXml.substring(0, insertIndex);
            String separator = prefix.endsWith("\n") ? "" : lineSep;
            return prefix + separator + blocks + pomXml.substring(insertIndex);
        }

        Matcher projectClose = CLOSING_PROJECT_TAG.matcher(pomXml);
        if (projectClose.find()) {
            int pos = projectClose.start();
            String wrapped = "    <dependencies>" + lineSep + blocks + "    </dependencies>" + lineSep;
            String prefix = pomXml.substring(0, pos);
            String separator = prefix.endsWith("\n") ? "" : lineSep;
            return prefix + separator + wrapped + pomXml.substring(pos);
        }
        return pomXml;
    }

    private static int findProjectDependenciesCloseIndex(String pomXml) {
        // Mask <dependencyManagement> blocks with spaces of equal length so indices remain exact.
        StringBuilder masked = new StringBuilder(pomXml);
        Matcher mgmtMatcher = DEPENDENCY_MANAGEMENT_BLOCK.matcher(pomXml);
        while (mgmtMatcher.find()) {
            for (int i = mgmtMatcher.start(); i < mgmtMatcher.end(); i++) {
                masked.setCharAt(i, ' ');
            }
        }
        Matcher closeMatcher = CLOSING_DEPENDENCIES_TAG.matcher(masked);
        if (closeMatcher.find()) {
            return closeMatcher.start();
        }
        return -1;
    }

    private static String readUtf8(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read " + file, ex);
        }
    }

    private static void writeUtf8(Path file, String content) {
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to write " + file, ex);
        }
    }
}
