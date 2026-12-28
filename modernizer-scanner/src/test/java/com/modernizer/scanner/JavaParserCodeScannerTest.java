package com.modernizer.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.core.model.IssueCategory;
import com.modernizer.core.model.MigrationManifest;
import com.modernizer.core.port.CodeScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaParserCodeScannerTest {

    private final CodeScanner scanner = new JavaParserCodeScanner();

    @Test
    void scansLegacyBenchmarkRepoIntoCompleteMigrationManifest() {
        Path benchmarkRepo = resolveBenchmarkRepo();

        MigrationManifest manifest = scanner.scan(benchmarkRepo);

        assertEquals(benchmarkRepo.toAbsolutePath().normalize().toString(), manifest.repoPath());
        assertEquals("1.8", manifest.currentJavaVersion());
        assertEquals("2.7.18", manifest.currentSpringBootVersion());
        assertEquals(5, manifest.baselineTestCount());
        assertEquals(
                Map.of("src/test/java/com/legacy/employee/EmployeeControllerTest.java", 10),
                manifest.assertionsPerTestFile()
        );
        // 2 POM issues + 10 javax.* issues + 1 WebSecurityConfigurerAdapter issue
        assertEquals(13, manifest.issues().size());
        assertEquals(2, manifest.issues().stream().filter(i -> i.category() == IssueCategory.POM_DEPENDENCY).count());
        assertEquals(10, manifest.issues().stream().filter(i -> i.category() == IssueCategory.JAVAX_NAMESPACE).count());
        assertEquals(1, manifest.issues().stream().filter(i -> i.category() == IssueCategory.SPRING_SECURITY_5).count());
    }

    @Test
    void scansModernRepoWithZeroIssuesAndPreservedTestBaseline(@TempDir Path tempRepo) throws IOException {
        Files.writeString(tempRepo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-parent</artifactId>
                        <version>3.4.1</version>
                    </parent>
                    <groupId>com.example</groupId>
                    <artifactId>modern-service</artifactId>
                    <version>1.0.0</version>
                    <properties>
                        <java.version>21</java.version>
                    </properties>
                </project>
                """);
        Path mainPkg = tempRepo.resolve("src/main/java/com/example");
        Path testPkg = tempRepo.resolve("src/test/java/com/example");
        Files.createDirectories(mainPkg);
        Files.createDirectories(testPkg);

        Files.writeString(mainPkg.resolve("Greeting.java"), """
                package com.example;

                public class Greeting {
                    public String hello() { return "hi"; }
                }
                """);
        Files.writeString(testPkg.resolve("GreetingTest.java"), """
                package com.example;

                import org.junit.jupiter.api.Test;
                import static org.junit.jupiter.api.Assertions.assertEquals;

                class GreetingTest {
                    @Test
                    void returnsGreeting() {
                        assertEquals("hi", new Greeting().hello());
                    }
                }
                """);

        MigrationManifest manifest = scanner.scan(tempRepo);

        assertEquals("21", manifest.currentJavaVersion());
        assertEquals("3.4.1", manifest.currentSpringBootVersion());
        assertTrue(manifest.issues().isEmpty());
        assertEquals(1, manifest.baselineTestCount());
        assertEquals(Map.of("src/test/java/com/example/GreetingTest.java", 1), manifest.assertionsPerTestFile());
    }

    @Test
    void serializesBenchmarkManifestToValidJson() throws Exception {
        MigrationManifest manifest = scanner.scan(resolveBenchmarkRepo());

        String json = ScannerReportCli.toJson(manifest);
        JsonNode root = new ObjectMapper().readTree(json);

        assertEquals("1.8", root.get("currentJavaVersion").asText());
        assertEquals("2.7.18", root.get("currentSpringBootVersion").asText());
        assertEquals(5, root.get("baselineTestCount").asInt());
        assertEquals(13, root.get("issues").size());
        assertEquals(10, root.get("assertionsPerTestFile")
                .get("src/test/java/com/legacy/employee/EmployeeControllerTest.java")
                .asInt());
    }

    private static Path resolveBenchmarkRepo() {
        Path fromRoot = Path.of("benchmark-repos/legacy-employee-crud");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        return Path.of("../benchmark-repos/legacy-employee-crud");
    }
}
