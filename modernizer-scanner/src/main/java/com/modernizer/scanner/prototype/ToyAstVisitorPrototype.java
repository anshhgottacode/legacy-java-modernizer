package com.modernizer.scanner.prototype;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Week 2 Day 2 toy prototype: traverses a JavaParser AST with {@link VoidVisitorAdapter}
 * to collect {@code javax.*} imports (with line numbers) and {@code @Test} method names.
 */
public class ToyAstVisitorPrototype {

    private static final List<String> DEFAULT_BENCHMARK_FILES = List.of(
            "benchmark-repos/legacy-employee-crud/src/main/java/com/legacy/employee/model/Employee.java",
            "benchmark-repos/legacy-employee-crud/src/main/java/com/legacy/employee/controller/EmployeeController.java",
            "benchmark-repos/legacy-employee-crud/src/test/java/com/legacy/employee/EmployeeControllerTest.java"
    );

    public record JavaxImport(String importName, boolean asterisk, int lineNumber) {
        public String formatted() {
            return importName + (asterisk ? ".*" : "") + " (line " + lineNumber + ")";
        }
    }

    public record ScanFindings(List<JavaxImport> javaxImports, List<String> testMethodNames) {}

    public static ScanFindings inspect(Path javaFile) throws IOException {
        if (javaFile == null || !Files.isRegularFile(javaFile)) {
            throw new IllegalArgumentException("Not a readable Java file: " + javaFile);
        }
        CompilationUnit cu = StaticJavaParser.parse(javaFile);
        return inspect(cu);
    }

    public static ScanFindings inspect(CompilationUnit cu) {
        List<JavaxImport> javaxImports = new ArrayList<>();
        List<String> testMethodNames = new ArrayList<>();
        Collector collector = new Collector(javaxImports, testMethodNames);
        cu.accept(new JavaxAndTestVisitor(), collector);
        return new ScanFindings(List.copyOf(javaxImports), List.copyOf(testMethodNames));
    }

    private record Collector(List<JavaxImport> javaxImports, List<String> testMethodNames) {}

    private static final class JavaxAndTestVisitor extends VoidVisitorAdapter<Collector> {

        @Override
        public void visit(ImportDeclaration n, Collector collector) {
            String name = n.getNameAsString();
            if (name.equals("javax") || name.startsWith("javax.")) {
                int line = n.getBegin().map(pos -> pos.line).orElse(-1);
                collector.javaxImports().add(new JavaxImport(name, n.isAsterisk(), line));
            }
            super.visit(n, collector);
        }

        @Override
        public void visit(MethodDeclaration n, Collector collector) {
            boolean isTest = n.getAnnotations().stream()
                    .map(ann -> ann.getNameAsString())
                    .anyMatch(name -> name.equals("Test") || name.endsWith(".Test"));
            if (isTest) {
                collector.testMethodNames().add(n.getNameAsString());
            }
            // Always call super.visit so nested/local classes inside methods are still traversed
            super.visit(n, collector);
        }
    }

    public static void main(String[] args) throws IOException {
        List<Path> targets = args.length > 0
                ? List.of(args).stream().map(Path::of).toList()
                : DEFAULT_BENCHMARK_FILES.stream().map(ToyAstVisitorPrototype::resolveBenchmarkPath).toList();

        for (Path target : targets) {
            ScanFindings findings = inspect(target);
            System.out.println("=== " + target + " ===");
            System.out.println("javax.* imports (" + findings.javaxImports().size() + "):");
            findings.javaxImports().forEach(imp -> System.out.println("  - " + imp.formatted()));
            System.out.println("@Test methods (" + findings.testMethodNames().size() + "):");
            findings.testMethodNames().forEach(name -> System.out.println("  - " + name));
        }
    }

    private static Path resolveBenchmarkPath(String relativePath) {
        Path fromRepoRoot = Path.of(relativePath);
        if (Files.isRegularFile(fromRepoRoot)) {
            return fromRepoRoot;
        }
        return Path.of("..").resolve(relativePath);
    }
}
