package com.modernizer.scanner;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Shared JavaParser parsing and deterministic path-walking utilities for {@code modernizer-scanner}.
 */
final class JavaSourceSupport {

    private static final ParserConfiguration PARSER_CONFIG = new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);

    private JavaSourceSupport() {
    }

    static List<Path> collectJavaFiles(Path rootDir) {
        if (!Files.isDirectory(rootDir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(rootDir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to walk source directory: " + rootDir, ex);
        }
    }

    static CompilationUnit parse(Path javaFile) {
        try {
            ParseResult<CompilationUnit> result = new JavaParser(PARSER_CONFIG).parse(javaFile);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                throw new IllegalStateException("Failed to parse Java file " + javaFile + ": " + result.getProblems());
            }
            return result.getResult().get();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read Java file: " + javaFile, ex);
        }
    }

    static String relativizeUnix(Path repoRoot, Path file) {
        return repoRoot.toAbsolutePath().normalize()
                .relativize(file.toAbsolutePath().normalize())
                .toString()
                .replace('\\', '/');
    }
}
