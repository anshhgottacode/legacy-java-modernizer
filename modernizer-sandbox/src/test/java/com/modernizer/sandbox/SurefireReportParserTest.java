package com.modernizer.sandbox;

import com.modernizer.core.model.TestFailure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurefireReportParserTest {

    private final SurefireReportParser parser = new SurefireReportParser();

    @Test
    void returnsEmptySummaryWhenReportsDirectoryDoesNotExist(@TempDir Path tempDir) {
        SurefireReportParser.SurefireSummary summary = parser.parse(tempDir);

        assertEquals(0, summary.totalTests());
        assertEquals(0, summary.failedTests());
        assertTrue(summary.testFailures().isEmpty());
    }

    @Test
    void parsesPassingFailuresAndErrorsAcrossMultipleSurefireXmlReports(@TempDir Path tempDir) throws IOException {
        Path reportsDir = Files.createDirectories(tempDir.resolve(SurefireReportParser.SUREFIRE_REPORTS_DIR));
        Files.writeString(reportsDir.resolve("TEST-com.example.PassingServiceTest.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="com.example.PassingServiceTest" tests="3" errors="0" skipped="0" failures="0">
                  <testcase name="createsUser" classname="com.example.PassingServiceTest" time="0.01"/>
                  <testcase name="updatesUser" classname="com.example.PassingServiceTest" time="0.01"/>
                  <testcase name="deletesUser" classname="com.example.PassingServiceTest" time="0.01"/>
                </testsuite>
                """);
        Files.writeString(reportsDir.resolve("TEST-com.example.EmployeeControllerTest.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="com.example.EmployeeControllerTest" tests="3" errors="1" skipped="0" failures="1">
                  <testcase name="listsEmployees" classname="com.example.EmployeeControllerTest" time="0.05"/>
                  <testcase name="requiresAuth" classname="com.example.EmployeeControllerTest" time="0.04">
                    <failure message="Status expected:&lt;401&gt; but was:&lt;200&gt;" type="org.opentest4j.AssertionFailedError">org.opentest4j.AssertionFailedError: Status expected:&lt;401&gt; but was:&lt;200&gt;
                      at com.example.EmployeeControllerTest.requiresAuth(EmployeeControllerTest.java:48)
                    </failure>
                  </testcase>
                  <testcase name="loadsContext" classname="com.example.EmployeeControllerTest" time="0.02">
                    <error message="NoSuchBeanDefinitionException" type="org.springframework.beans.factory.NoSuchBeanDefinitionException">org.springframework.beans.factory.NoSuchBeanDefinitionException: missing bean
                      at com.example.EmployeeControllerTest.loadsContext(EmployeeControllerTest.java:12)
                    </error>
                  </testcase>
                </testsuite>
                """);
        // Non-TEST XML files should be ignored
        Files.writeString(reportsDir.resolve("com.example.EmployeeControllerTest.txt"), "text report");

        SurefireReportParser.SurefireSummary summary = parser.parse(tempDir);

        assertEquals(6, summary.totalTests());
        assertEquals(2, summary.failedTests());
        assertEquals(List.of(
                new TestFailure(
                        "com.example.EmployeeControllerTest",
                        "requiresAuth",
                        "Status expected:<401> but was:<200>",
                        "org.opentest4j.AssertionFailedError: Status expected:<401> but was:<200>\n      at com.example.EmployeeControllerTest.requiresAuth(EmployeeControllerTest.java:48)"
                ),
                new TestFailure(
                        "com.example.EmployeeControllerTest",
                        "loadsContext",
                        "NoSuchBeanDefinitionException",
                        "org.springframework.beans.factory.NoSuchBeanDefinitionException: missing bean\n      at com.example.EmployeeControllerTest.loadsContext(EmployeeControllerTest.java:12)"
                )
        ), summary.testFailures());
    }

    @Test
    void rejectsDocTypeEntitiesAndClearsStaleReports(@TempDir Path tempDir) throws IOException {
        Path reportsDir = Files.createDirectories(tempDir.resolve(SurefireReportParser.SUREFIRE_REPORTS_DIR));
        Path xxeReport = reportsDir.resolve("TEST-xxe.xml");
        Files.writeString(xxeReport, """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE testsuite [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                <testsuite name="XxeTest" tests="1" errors="0" skipped="0" failures="0"/>
                """);

        assertThrows(IllegalStateException.class, () -> parser.parse(tempDir));

        parser.clearPreviousReports(tempDir);
        assertFalse(Files.exists(xxeReport));
    }
}
