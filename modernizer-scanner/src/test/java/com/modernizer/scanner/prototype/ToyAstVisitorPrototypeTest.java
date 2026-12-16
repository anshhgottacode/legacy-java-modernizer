package com.modernizer.scanner.prototype;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ToyAstVisitorPrototypeTest {

    @TempDir
    Path tempDir;

    @Test
    void collectsJavaxImportsAndTestMethodsIncludingNestedClasses() throws IOException {
        Path sample = tempDir.resolve("LegacySampleTest.java");
        Files.writeString(sample, """
                package com.legacy.sample;

                import javax.persistence.*;
                import javax.servlet.http.HttpServletRequest;
                import java.util.List;
                import org.junit.Test;

                // javax.validation.Valid inside comment should be ignored

                public class LegacySampleTest {

                    public void helperMethod() {
                        String ignored = "import javax.xml.bind.JAXBContext;";
                    }

                    @Test
                    public void topLevelTest() {
                    }

                    class NestedSuite {
                        @org.junit.Test
                        public void nestedQualifiedTest() {
                        }
                    }
                }
                """);

        ToyAstVisitorPrototype.ScanFindings findings = ToyAstVisitorPrototype.inspect(sample);

        assertEquals(List.of(
                new ToyAstVisitorPrototype.JavaxImport("javax.persistence", true, 3),
                new ToyAstVisitorPrototype.JavaxImport("javax.servlet.http.HttpServletRequest", false, 4)
        ), findings.javaxImports());

        assertEquals(List.of("topLevelTest", "nestedQualifiedTest"), findings.testMethodNames());
    }

    @Test
    void rejectsMissingFile() {
        Path missing = tempDir.resolve("Missing.java");
        assertThrows(IllegalArgumentException.class, () -> ToyAstVisitorPrototype.inspect(missing));
    }
}
