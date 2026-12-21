package com.modernizer.sandbox;

import com.modernizer.core.model.TestFailure;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Parses Maven Surefire {@code target/surefire-reports/TEST-*.xml} files using Java's
 * built-in DOM XML parser ({@link DocumentBuilderFactory}) into structured {@link TestFailure}s.
 */
public final class SurefireReportParser {

    static final String SUREFIRE_REPORTS_DIR = "target/surefire-reports";

    /**
     * Aggregated test counts and failures across all Surefire suite reports.
     */
    public record SurefireSummary(
            int totalTests,
            int failedTests,
            List<TestFailure> testFailures
    ) {
        public SurefireSummary {
            testFailures = testFailures == null ? List.of() : List.copyOf(testFailures);
        }

        public static SurefireSummary empty() {
            return new SurefireSummary(0, 0, List.of());
        }
    }

    /**
     * Parses all {@code TEST-*.xml} files under {@code <repoRoot>/target/surefire-reports}.
     */
    public SurefireSummary parse(Path repoRoot) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        Path reportsDir = repoRoot.resolve(SUREFIRE_REPORTS_DIR);
        if (!Files.isDirectory(reportsDir)) {
            return SurefireSummary.empty();
        }

        List<Path> reportFiles = collectReportFiles(reportsDir);
        if (reportFiles.isEmpty()) {
            return SurefireSummary.empty();
        }

        DocumentBuilder builder = newSecureDocumentBuilder();
        int totalTests = 0;
        int failedTests = 0;
        List<TestFailure> failures = new ArrayList<>();

        for (Path reportFile : reportFiles) {
            Document document = parseXml(builder, reportFile);
            Element suite = document.getDocumentElement();
            if (suite == null || !"testsuite".equals(suite.getTagName())) {
                continue;
            }

            String suiteName = suite.getAttribute("name");
            int suiteFailuresBefore = failures.size();
            NodeList testCases = suite.getElementsByTagName("testcase");

            for (int i = 0; i < testCases.getLength(); i++) {
                Element testCase = (Element) testCases.item(i);
                extractFailure(testCase, suiteName, "failure").ifPresent(failures::add);
                extractFailure(testCase, suiteName, "error").ifPresent(failures::add);
            }

            int suiteTests = parseNonNegativeInt(suite.getAttribute("tests"), testCases.getLength());
            int suiteFailuresCount = parseNonNegativeInt(suite.getAttribute("failures"), 0)
                    + parseNonNegativeInt(suite.getAttribute("errors"), 0);
            int parsedCaseFailures = failures.size() - suiteFailuresBefore;

            totalTests += suiteTests;
            failedTests += Math.max(suiteFailuresCount, parsedCaseFailures);
        }

        return new SurefireSummary(totalTests, failedTests, failures);
    }

    /**
     * Removes any stale {@code TEST-*.xml} files before starting a fresh containerized test run.
     */
    void clearPreviousReports(Path repoRoot) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        Path reportsDir = repoRoot.resolve(SUREFIRE_REPORTS_DIR);
        if (!Files.isDirectory(reportsDir)) {
            return;
        }
        for (Path reportFile : collectReportFiles(reportsDir)) {
            try {
                Files.deleteIfExists(reportFile);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to clear stale Surefire report: " + reportFile, ex);
            }
        }
    }

    private static List<Path> collectReportFiles(Path reportsDir) {
        try (Stream<Path> files = Files.list(reportsDir)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.startsWith("TEST-") && name.endsWith(".xml");
                    })
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to list Surefire reports in: " + reportsDir, ex);
        }
    }

    private static java.util.Optional<TestFailure> extractFailure(
            Element testCase,
            String suiteName,
            String tagName
    ) {
        NodeList nodes = testCase.getElementsByTagName(tagName);
        if (nodes.getLength() == 0) {
            return java.util.Optional.empty();
        }
        Element failureEl = (Element) nodes.item(0);
        String testClass = firstNonBlank(testCase.getAttribute("classname"), suiteName, "UnknownTestClass");
        String testMethod = firstNonBlank(testCase.getAttribute("name"), "unknownMethod");
        String stackTrace = failureEl.getTextContent() == null ? "" : failureEl.getTextContent().trim();
        String message = firstNonBlank(
                failureEl.getAttribute("message"),
                failureEl.getAttribute("type"),
                firstLine(stackTrace),
                tagName
        );
        return java.util.Optional.of(new TestFailure(testClass, testMethod, message, stackTrace));
    }

    private static DocumentBuilder newSecureDocumentBuilder() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder();
        } catch (ParserConfigurationException ex) {
            throw new IllegalStateException("Failed to configure secure XML DocumentBuilder", ex);
        }
    }

    private static Document parseXml(DocumentBuilder builder, Path reportFile) {
        try {
            return builder.parse(reportFile.toFile());
        } catch (SAXException | IOException ex) {
            throw new IllegalStateException("Failed to parse Surefire XML report: " + reportFile, ex);
        }
    }

    private static int parseNonNegativeInt(String rawValue, int fallback) {
        if (rawValue == null || rawValue.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(rawValue.trim());
            return Math.max(parsed, 0);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return "";
    }

    private static String firstLine(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int newline = text.indexOf('\n');
        return (newline >= 0 ? text.substring(0, newline) : text).trim();
    }
}
