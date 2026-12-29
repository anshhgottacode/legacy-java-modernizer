package com.modernizer.agents.orchestrator;

import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestRunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PomDependencyInjectorTest {

    @Test
    void injectsMissingJaxbApiAndRuntimeIdempotently(@TempDir Path tempDir) throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        String initial = """
                <project>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>org.example</groupId>
                                <artifactId>bom-entry</artifactId>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                    <dependencies>
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-web</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;
        Files.writeString(pom, initial);

        TestRunResult jaxbCompileFail = new TestRunResult(
                false, false, 0, 0, 100L,
                List.of(new CompilerError("src/main/java/OrderXmlMapper.java", 3, 1, "package jakarta.xml.bind does not exist")),
                List.of()
        );

        List<String> firstAdded = PomDependencyInjector.injectMissingDependencies(tempDir, jaxbCompileFail);
        assertEquals(List.of("jakarta.xml.bind-api", "jaxb-runtime"), firstAdded);

        String updated = Files.readString(pom);
        // Must land inside project <dependencies>, NOT inside <dependencyManagement>.
        int mgmtClose = updated.indexOf("</dependencyManagement>");
        assertTrue(updated.indexOf("jakarta.xml.bind-api") > mgmtClose);
        assertTrue(updated.indexOf("jaxb-runtime") > mgmtClose);
        assertTrue(updated.contains("<scope>runtime</scope>"));

        // Second run must be a no-op.
        assertEquals(List.of(), PomDependencyInjector.injectMissingDependencies(tempDir, jaxbCompileFail));
        assertEquals(updated, Files.readString(pom));
    }

    @Test
    void skipsWhenErrorsAreUnrelatedOrAlreadyPresent(@TempDir Path tempDir) throws Exception {
        Path pom = tempDir.resolve("pom.xml");
        String existingWithApi = """
                <project>
                    <dependencies>
                        <dependency>
                            <groupId>jakarta.xml.bind</groupId>
                            <artifactId>jakarta.xml.bind-api</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;
        Files.writeString(pom, existingWithApi);

        TestRunResult unrelated = new TestRunResult(
                false, false, 0, 0, 100L,
                List.of(new CompilerError("App.java", 1, 1, "cannot find symbol: class Foo")),
                List.of()
        );
        assertEquals(List.of(), PomDependencyInjector.injectMissingDependencies(tempDir, unrelated));
        assertFalse(Files.readString(pom).contains("jaxb-runtime"));

        TestRunResult jaxbError = new TestRunResult(
                false, false, 0, 0, 100L,
                List.of(new CompilerError("App.java", 1, 1, "package javax.xml.bind does not exist")),
                List.of()
        );
        assertEquals(List.of("jaxb-runtime"), PomDependencyInjector.injectMissingDependencies(tempDir, jaxbError));
        String after = Files.readString(pom);
        assertEquals(1, after.split("jakarta\\.xml\\.bind-api", -1).length - 1);
        assertTrue(after.contains("jaxb-runtime"));
    }
}
