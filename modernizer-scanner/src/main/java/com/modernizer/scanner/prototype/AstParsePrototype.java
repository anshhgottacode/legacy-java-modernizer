package com.modernizer.scanner.prototype;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.PackageDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Week 2 Day 1 toy prototype: parses a Java source file into a JavaParser
 * {@link CompilationUnit} AST and inspects its top-level structure.
 */
public class AstParsePrototype {

    private static final String DEFAULT_BENCHMARK_FILE =
            "benchmark-repos/legacy-employee-crud/src/main/java/com/legacy/employee/model/Employee.java";

    public record AstSummary(
            String packageName,
            int importCount,
            List<String> typeNames,
            int methodCount
    ) {}

    public static CompilationUnit parseFile(Path javaFile) throws IOException {
        if (javaFile == null || !Files.isRegularFile(javaFile)) {
            throw new IllegalArgumentException("Not a readable Java file: " + javaFile);
        }
        return StaticJavaParser.parse(javaFile);
    }

    public static AstSummary summarize(CompilationUnit cu) {
        String packageName = cu.getPackageDeclaration()
                .map(PackageDeclaration::getNameAsString)
                .orElse("<default>");

        List<String> typeNames = cu.getTypes().stream()
                .map(TypeDeclaration::getNameAsString)
                .toList();

        int methodCount = cu.getTypes().stream()
                .mapToInt(type -> type.getMethods().size())
                .sum();

        return new AstSummary(packageName, cu.getImports().size(), typeNames, methodCount);
    }

    public static void main(String[] args) throws IOException {
        Path target = args.length > 0 ? Path.of(args[0]) : resolveDefaultBenchmarkFile();
        CompilationUnit cu = parseFile(target);
        AstSummary summary = summarize(cu);

        System.out.println("Parsed file : " + target);
        System.out.println("Package     : " + summary.packageName());
        System.out.println("Types       : " + summary.typeNames());
        System.out.println("Imports     : " + summary.importCount());
        System.out.println("Methods     : " + summary.methodCount());
        cu.getImports().forEach(imp -> System.out.println("  import " + imp.getNameAsString()));
    }

    private static Path resolveDefaultBenchmarkFile() {
        Path fromRepoRoot = Path.of(DEFAULT_BENCHMARK_FILE);
        if (Files.isRegularFile(fromRepoRoot)) {
            return fromRepoRoot;
        }
        return Path.of("..").resolve(DEFAULT_BENCHMARK_FILE);
    }
}
