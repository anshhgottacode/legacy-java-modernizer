package com.modernizer.core.mock;

import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.IssueCategory;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.port.CodeScanner;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Deterministic {@link CodeScanner} mock modeled on {@code benchmark-repos/legacy-employee-crud}
 * so Partner B can build and test planner/orchestrator workflows before the real AST scanner lands.
 */
public class MockCodeScanner implements CodeScanner {

    @Override
    public MigrationManifest scan(Path repoPath) {
        String resolvedPath = repoPath == null ? "/mock/legacy-employee-crud" : repoPath.toString();
        List<CodeIssue> issues = List.of(
                new CodeIssue(
                        "pom.xml",
                        10,
                        IssueCategory.POM_DEPENDENCY,
                        "spring-boot-starter-parent:2.7.18",
                        "Upgrade Spring Boot parent from 2.7.18 to 3.4.1 and Java version from 1.8 to 21"
                ),
                new CodeIssue(
                        "src/main/java/com/legacy/employee/model/Employee.java",
                        3,
                        IssueCategory.JAVAX_NAMESPACE,
                        "javax.persistence.*",
                        "Replace javax.persistence.* imports with jakarta.persistence.*"
                ),
                new CodeIssue(
                        "src/main/java/com/legacy/employee/controller/EmployeeController.java",
                        4,
                        IssueCategory.JAVAX_NAMESPACE,
                        "javax.validation.Valid",
                        "Replace javax.validation.* and javax.servlet.* imports with jakarta.*"
                ),
                new CodeIssue(
                        "src/main/java/com/legacy/employee/config/SecurityConfig.java",
                        14,
                        IssueCategory.SPRING_SECURITY_5,
                        "WebSecurityConfigurerAdapter",
                        "Replace WebSecurityConfigurerAdapter with SecurityFilterChain and UserDetailsService beans"
                )
        );

        return new MigrationManifest(
                resolvedPath,
                "1.8",
                "2.7.18",
                issues,
                5,
                Map.of("src/test/java/com/legacy/employee/EmployeeControllerTest.java", 8)
        );
    }
}
