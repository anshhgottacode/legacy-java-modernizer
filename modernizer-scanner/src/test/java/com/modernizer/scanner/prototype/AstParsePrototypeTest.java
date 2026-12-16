package com.modernizer.scanner.prototype;

import com.github.javaparser.ast.CompilationUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AstParsePrototypeTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesJavaFileAndSummarizesAst() throws IOException {
        Path sample = tempDir.resolve("SampleEmployee.java");
        Files.writeString(sample, """
                package com.legacy.sample;

                import javax.persistence.Entity;
                import javax.persistence.Id;
                // Deliberately mentions javax.validation.Valid inside a comment

                @Entity
                public class SampleEmployee {
                    @Id
                    private Long id;

                    public Long getId() {
                        return id;
                    }
                }
                """);

        CompilationUnit cu = AstParsePrototype.parseFile(sample);
        AstParsePrototype.AstSummary summary = AstParsePrototype.summarize(cu);

        assertEquals("com.legacy.sample", summary.packageName());
        assertEquals(2, summary.importCount());
        assertEquals(List.of("SampleEmployee"), summary.typeNames());
        assertEquals(1, summary.methodCount());
    }

    @Test
    void rejectsMissingFile() {
        Path missing = tempDir.resolve("DoesNotExist.java");
        assertThrows(IllegalArgumentException.class, () -> AstParsePrototype.parseFile(missing));
    }
}
