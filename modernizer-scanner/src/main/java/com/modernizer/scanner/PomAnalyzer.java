package com.modernizer.scanner;

import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.IssueCategory;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Properties;

/**
 * Parses a repository's {@code pom.xml} with {@link MavenXpp3Reader} to extract
 * Java and Spring Boot versions and report legacy build configuration issues.
 */
public final class PomAnalyzer {

    private static final int TARGET_JAVA_VERSION = 21;
    private static final int TARGET_SPRING_BOOT_MAJOR = 3;
    private static final String TARGET_SPRING_BOOT_VERSION = "3.4.1";
    private static final String SPRING_BOOT_GROUP = "org.springframework.boot";
    private static final String SPRING_BOOT_PARENT = "spring-boot-starter-parent";
    private static final List<String> JAVA_VERSION_PROPERTIES = List.of(
            "java.version",
            "maven.compiler.release",
            "maven.compiler.source",
            "maven.compiler.target"
    );

    /**
     * Extracted baseline build metadata and POM-level migration issues.
     */
    public record PomAnalysisResult(
            String javaVersion,
            String springBootVersion,
            List<CodeIssue> issues
    ) {
        public PomAnalysisResult {
            issues = issues == null ? List.of() : List.copyOf(issues);
        }
    }

    /**
     * Analyzes {@code pom.xml} inside {@code repoPath} (or {@code repoPath} itself if it points to a file).
     */
    public PomAnalysisResult analyze(Path repoPath) {
        Objects.requireNonNull(repoPath, "repoPath must not be null");
        Path pomFile = Files.isRegularFile(repoPath) ? repoPath : repoPath.resolve("pom.xml");
        if (!Files.isRegularFile(pomFile)) {
            throw new IllegalArgumentException("No pom.xml found at: " + pomFile);
        }

        Model model = readModel(pomFile);
        String javaVersion = extractJavaVersion(model);
        String springBootVersion = extractSpringBootVersion(model);

        List<CodeIssue> issues = new ArrayList<>();
        parseJavaMajor(javaVersion).ifPresent(major -> {
            if (major < TARGET_JAVA_VERSION) {
                issues.add(new CodeIssue(
                        "pom.xml",
                        1,
                        IssueCategory.POM_DEPENDENCY,
                        "java.version:" + javaVersion,
                        "Upgrade Java version from " + javaVersion + " to " + TARGET_JAVA_VERSION
                ));
            }
        });

        parseLeadingMajor(springBootVersion).ifPresent(major -> {
            if (major < TARGET_SPRING_BOOT_MAJOR) {
                issues.add(new CodeIssue(
                        "pom.xml",
                        1,
                        IssueCategory.POM_DEPENDENCY,
                        SPRING_BOOT_PARENT + ":" + springBootVersion,
                        "Upgrade " + SPRING_BOOT_PARENT + " from " + springBootVersion + " to " + TARGET_SPRING_BOOT_VERSION
                ));
            }
        });

        return new PomAnalysisResult(javaVersion, springBootVersion, issues);
    }

    private static Model readModel(Path pomFile) {
        MavenXpp3Reader reader = new MavenXpp3Reader();
        try (Reader fileReader = Files.newBufferedReader(pomFile, StandardCharsets.UTF_8)) {
            return reader.read(fileReader);
        } catch (IOException | XmlPullParserException ex) {
            throw new IllegalStateException("Failed to parse pom.xml at: " + pomFile, ex);
        }
    }

    private static String extractJavaVersion(Model model) {
        Properties properties = model.getProperties();
        if (properties == null) {
            return "unknown";
        }
        for (String key : JAVA_VERSION_PROPERTIES) {
            String value = properties.getProperty(key);
            if (isResolvedValue(value)) {
                return value.trim();
            }
        }
        return "unknown";
    }

    private static String extractSpringBootVersion(Model model) {
        Parent parent = model.getParent();
        if (parent == null) {
            return "none";
        }
        if (SPRING_BOOT_GROUP.equals(parent.getGroupId())
                && SPRING_BOOT_PARENT.equals(parent.getArtifactId())
                && isResolvedValue(parent.getVersion())) {
            return parent.getVersion().trim();
        }
        return "none";
    }

    private static boolean isResolvedValue(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return !trimmed.isEmpty() && !trimmed.startsWith("${");
    }

    private static OptionalInt parseJavaMajor(String version) {
        if ("unknown".equals(version) || "none".equals(version)) {
            return OptionalInt.empty();
        }
        if (version.startsWith("1.")) {
            return parseLeadingMajor(version.substring(2));
        }
        return parseLeadingMajor(version);
    }

    private static OptionalInt parseLeadingMajor(String version) {
        if (version == null || version.isBlank() || "unknown".equals(version) || "none".equals(version)) {
            return OptionalInt.empty();
        }
        String[] parts = version.split("[.\\-]");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(parts[0]));
        } catch (NumberFormatException ex) {
            return OptionalInt.empty();
        }
    }
}
