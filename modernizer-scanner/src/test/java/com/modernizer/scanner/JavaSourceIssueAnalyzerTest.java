package com.modernizer.scanner;

import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.IssueCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaSourceIssueAnalyzerTest {

    private final JavaSourceIssueAnalyzer analyzer = new JavaSourceIssueAnalyzer();

    @Test
    void detectsJavaxAndSpringSecurity5InBenchmarkRepo() {
        List<CodeIssue> issues = analyzer.scan(resolveBenchmarkRepo());

        long javaxCount = issues.stream()
                .filter(issue -> issue.category() == IssueCategory.JAVAX_NAMESPACE)
                .count();
        assertEquals(10, javaxCount);

        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.JAVAX_NAMESPACE
                        && issue.filePath().equals("src/main/java/com/legacy/employee/model/Employee.java")
                        && issue.symbol().equals("javax.persistence.Entity")
                        && issue.lineNumber() == 4));

        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.JAVAX_NAMESPACE
                        && issue.filePath().equals("src/main/java/com/legacy/employee/controller/EmployeeController.java")
                        && issue.symbol().equals("javax.servlet.http.HttpServletRequest")
                        && issue.lineNumber() == 15));

        List<CodeIssue> securityIssues = issues.stream()
                .filter(issue -> issue.category() == IssueCategory.SPRING_SECURITY_5)
                .toList();
        assertEquals(1, securityIssues.size());
        assertEquals("src/main/java/com/legacy/employee/config/SecurityConfig.java", securityIssues.get(0).filePath());
        assertEquals(14, securityIssues.get(0).lineNumber());
        assertEquals("WebSecurityConfigurerAdapter", securityIssues.get(0).symbol());
    }

    @Test
    void detectsRemovedJdk8ApisAndWildcardAndInlineQualifiedUsages(@TempDir Path tempRepo) throws IOException {
        Path pkgDir = tempRepo.resolve("src/main/java/com/example");
        Files.createDirectories(pkgDir);
        Files.writeString(pkgDir.resolve("LegacyCodec.java"), """
                package com.example;

                import javax.xml.bind.*;
                import sun.misc.BASE64Encoder;
                import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;

                @EnableGlobalMethodSecurity(prePostEnabled = true)
                public class LegacyCodec {
                    public String encode(byte[] bytes) {
                        new sun.misc.BASE64Decoder();
                        return new BASE64Encoder().encode(bytes);
                    }
                }
                """);

        List<CodeIssue> issues = analyzer.scan(tempRepo);

        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.REMOVED_JDK_API
                        && issue.symbol().equals("javax.xml.bind.*")
                        && issue.lineNumber() == 3));
        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.REMOVED_JDK_API
                        && issue.symbol().equals("sun.misc.BASE64Encoder")
                        && issue.lineNumber() == 4));
        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.SPRING_SECURITY_5
                        && issue.symbol().equals("EnableGlobalMethodSecurity")
                        && issue.lineNumber() == 7));
        assertTrue(issues.stream().anyMatch(issue ->
                issue.category() == IssueCategory.REMOVED_JDK_API
                        && issue.symbol().equals("sun.misc.BASE64Decoder")
                        && issue.lineNumber() == 10));
    }

    @Test
    void returnsNoIssuesForModernJakartaAndSecurity6Code(@TempDir Path tempRepo) throws IOException {
        Path pkgDir = tempRepo.resolve("src/main/java/com/modern");
        Files.createDirectories(pkgDir);
        Files.writeString(pkgDir.resolve("ModernApp.java"), """
                package com.modern;

                import jakarta.persistence.Entity;
                import jakarta.validation.Valid;
                import java.util.Base64;
                import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

                @EnableMethodSecurity
                @Entity
                public class ModernApp {
                    public String encode(@Valid byte[] data) {
                        return Base64.getEncoder().encodeToString(data);
                    }
                }
                """);

        List<CodeIssue> issues = analyzer.scan(tempRepo);

        assertTrue(issues.isEmpty());
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos/legacy-employee-crud");
    }
}
