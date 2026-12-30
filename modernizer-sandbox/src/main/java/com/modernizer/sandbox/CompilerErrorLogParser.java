package com.modernizer.sandbox;

import com.modernizer.core.model.CompilerError;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Maven {@code javac} diagnostic lines into structured {@link CompilerError} records.
 */
public final class CompilerErrorLogParser {

    static final String CONTAINER_WORKSPACE_PREFIX = "/workspace/";

    private static final Pattern JAVAC_ERROR_PATTERN =
            Pattern.compile("^\\[ERROR]\\s+(.+?\\.java):\\[(\\d+)(?:,(\\d+))?]\\s+(.+)$");
    private static final Pattern CONTINUATION_DETAIL_PATTERN =
            Pattern.compile("^\\[ERROR]\\s{2,}(\\S.*)$");

    /**
     * Extracts all {@link CompilerError} diagnostics from raw Maven build output.
     */
    public List<CompilerError> parse(String mavenLog, Path repoRoot) {
        if (mavenLog == null || mavenLog.isBlank()) {
            return List.of();
        }
        String normalizedRepoPrefix = normalizePrefix(repoRoot);
        Set<CompilerError> errors = new LinkedHashSet<>();
        CompilerError pending = null;

        for (String rawLine : mavenLog.split("\\R")) {
            Matcher errorMatcher = JAVAC_ERROR_PATTERN.matcher(rawLine);
            if (errorMatcher.matches()) {
                if (pending != null) {
                    errors.add(pending);
                }
                String filePath = normalizeFilePath(errorMatcher.group(1), normalizedRepoPrefix);
                int line = Integer.parseInt(errorMatcher.group(2));
                int column = errorMatcher.group(3) != null ? Integer.parseInt(errorMatcher.group(3)) : 0;
                String message = errorMatcher.group(4).trim();
                pending = new CompilerError(filePath, line, column, message);
                continue;
            }

            if (pending != null) {
                Matcher detailMatcher = CONTINUATION_DETAIL_PATTERN.matcher(rawLine);
                if (detailMatcher.matches()) {
                    String detail = collapseSpaces(detailMatcher.group(1));
                    pending = new CompilerError(
                            pending.filePath(),
                            pending.lineNumber(),
                            pending.columnNumber(),
                            pending.message() + " | " + detail
                    );
                } else {
                    errors.add(pending);
                    pending = null;
                }
            }
        }

        if (pending != null) {
            errors.add(pending);
        }
        return List.copyOf(errors);
    }

    /**
     * Determines whether compilation succeeded given the container exit code, raw log,
     * and parsed compiler errors.
     */
    public boolean didCompile(int exitCode, String mavenLog, List<CompilerError> compilerErrors) {
        Objects.requireNonNull(compilerErrors, "compilerErrors must not be null");
        if (!compilerErrors.isEmpty()) {
            return false;
        }
        String safeLog = mavenLog == null ? "" : mavenLog;
        if (safeLog.contains("COMPILATION ERROR")) {
            return false;
        }
        return exitCode == 0 || hasSurefireOutput(safeLog);
    }

    private static boolean hasSurefireOutput(String mavenLog) {
        return mavenLog.contains("maven-surefire-plugin")
                || mavenLog.contains("--- surefire:")
                || mavenLog.contains("Tests run:");
    }

    private static String normalizePrefix(Path repoRoot) {
        if (repoRoot == null) {
            return "";
        }
        // A Windows absolute path in a log/test is relative to Path on Linux.
        // Preserve the drive prefix instead of prepending the Linux working directory.
        String raw = repoRoot.toString().replace('\\', '/');
        Path normalized = raw.matches("^[A-Za-z]:/.*") ? Path.of(raw).normalize() : repoRoot.toAbsolutePath().normalize();
        String unix = normalized.toString().replace('\\', '/');
        return unix.endsWith("/") ? unix : unix + "/";
    }

    private static String normalizeFilePath(String rawPath, String normalizedRepoPrefix) {
        String unix = rawPath.trim().replace('\\', '/');
        if (unix.length() >= 3 && unix.charAt(0) == '/' && Character.isLetter(unix.charAt(1)) && unix.charAt(2) == ':') {
            unix = unix.substring(1);
        }
        if (unix.startsWith(CONTAINER_WORKSPACE_PREFIX)) {
            return unix.substring(CONTAINER_WORKSPACE_PREFIX.length());
        }
        if (!normalizedRepoPrefix.isEmpty() && unix.startsWith(normalizedRepoPrefix)) {
            return unix.substring(normalizedRepoPrefix.length());
        }
        if (unix.startsWith("/")) {
            return unix.substring(1);
        }
        return unix;
    }

    private static String collapseSpaces(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }
}
