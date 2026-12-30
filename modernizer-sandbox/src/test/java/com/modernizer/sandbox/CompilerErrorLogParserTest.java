package com.modernizer.sandbox;

import com.modernizer.core.model.CompilerError;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompilerErrorLogParserTest {

    private final CompilerErrorLogParser parser = new CompilerErrorLogParser();

    @Test
    void parsesJavacErrorsWithContinuationDetailsAndNormalizesWorkspacePath() {
        String mavenLog = """
                [INFO] Compiling 5 source files with javac [debug release 21] to target/classes
                [ERROR] COMPILATION ERROR :
                [INFO] -------------------------------------------------------------
                [ERROR] /workspace/src/main/java/com/legacy/employee/config/SecurityConfig.java:[8,72] cannot find symbol
                [ERROR]   symbol:   class WebSecurityConfigurerAdapter
                [ERROR]   location: class com.legacy.employee.config.SecurityConfig
                [ERROR] /workspace/src/main/java/com/legacy/employee/model/Employee.java:[3,25] package javax.persistence does not exist
                [INFO] 2 errors
                [INFO] -------------------------------------------------------------
                [ERROR] Failed to execute goal org.apache.maven.plugins:maven-compiler-plugin:3.13.0:compile
                """;

        List<CompilerError> errors = parser.parse(mavenLog, Path.of("benchmark-repos/legacy-employee-crud"));

        assertEquals(2, errors.size());
        assertEquals(
                new CompilerError(
                        "src/main/java/com/legacy/employee/config/SecurityConfig.java",
                        8,
                        72,
                        "cannot find symbol | symbol: class WebSecurityConfigurerAdapter | location: class com.legacy.employee.config.SecurityConfig"
                ),
                errors.get(0)
        );
        assertEquals(
                new CompilerError(
                        "src/main/java/com/legacy/employee/model/Employee.java",
                        3,
                        25,
                        "package javax.persistence does not exist"
                ),
                errors.get(1)
        );
        assertFalse(parser.didCompile(1, mavenLog, errors));
    }

    @Test
    void parsesErrorsWithoutColumnNumbersAndWindowsHostPaths() {
        Path repoRoot = Path.of("C:/work/demo-app");
        String mavenLog = """
                [ERROR] C:\\work\\demo-app\\src\\main\\java\\com\\example\\App.java:[14] incompatible types: int cannot be converted to String
                [ERROR] /C:/work/demo-app/src/main/java/com/example/Other.java:[9,5] cannot find symbol
                """;

        List<CompilerError> errors = parser.parse(mavenLog, repoRoot);

        assertEquals(2, errors.size());
        assertEquals(
                new CompilerError(
                        "src/main/java/com/example/App.java",
                        14,
                        0,
                        "incompatible types: int cannot be converted to String"
                ),
                errors.get(0)
        );
        assertEquals(
                new CompilerError(
                        "src/main/java/com/example/Other.java",
                        9,
                        5,
                        "cannot find symbol"
                ),
                errors.get(1)
        );
    }

    @Test
    void normalizesWindowsRootWithBackslashesOnAnyHost() {
        String mavenLog = "[ERROR] C:/work/demo-app/src/main/java/App.java:[1] cannot find symbol";
        List<CompilerError> errors = parser.parse(mavenLog, Path.of("C:\\work\\demo-app"));
        assertEquals("src/main/java/App.java", errors.getFirst().filePath());
    }

    @Test
    void distinguishesTestFailureAfterCleanCompilationFromCompileFailure() {
        String surefireFailureLog = """
                [INFO] --- surefire:3.5.2:test (default-test) @ legacy-employee-crud ---
                [ERROR] Tests run: 5, Failures: 1, Errors: 0, Skipped: 0
                """;
        String pomFailureLog = """
                [ERROR] Non-parseable POM /workspace/pom.xml: expected start tag
                """;

        assertTrue(parser.didCompile(1, surefireFailureLog, List.of()));
        assertFalse(parser.didCompile(1, pomFailureLog, List.of()));
        assertTrue(parser.didCompile(0, "[INFO] BUILD SUCCESS", List.of()));
    }

    @Test
    void deduplicatesIdenticalCompilerErrorsWhilePreservingOrder() {
        String mavenLog = """
                [ERROR] /workspace/src/main/java/com/legacy/employee/config/SecurityConfig.java:[26,149] ';' expected
                [ERROR] /workspace/src/main/java/com/legacy/employee/config/SecurityConfig.java:[26,149] ';' expected
                [ERROR] /workspace/src/main/java/com/legacy/employee/model/Employee.java:[10,1] class, interface, enum, or record expected
                [ERROR] /workspace/src/main/java/com/legacy/employee/config/SecurityConfig.java:[26,149] ';' expected
                """;

        List<CompilerError> errors = parser.parse(mavenLog, Path.of("benchmark-repos/legacy-employee-crud"));

        assertEquals(2, errors.size());
        assertEquals("src/main/java/com/legacy/employee/config/SecurityConfig.java", errors.get(0).filePath());
        assertEquals(26, errors.get(0).lineNumber());
        assertEquals(149, errors.get(0).columnNumber());
        assertEquals("src/main/java/com/legacy/employee/model/Employee.java", errors.get(1).filePath());
    }
}
