package com.modernizer.scanner;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.MarkerAnnotationExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.modernizer.core.model.CodeIssue;
import com.modernizer.core.model.IssueCategory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Walks Java source trees ({@code src/main/java} and {@code src/test/java}) with JavaParser
 * to detect legacy {@code javax.*} namespaces, Spring Security 5 constructs, and removed JDK 8 APIs.
 */
public final class JavaSourceIssueAnalyzer {

    private static final List<String> SOURCE_ROOTS = List.of("src/main/java", "src/test/java");
    private static final List<String> JAVAX_PREFIXES = List.of(
            "javax.persistence",
            "javax.servlet",
            "javax.validation"
    );
    private static final Set<String> REMOVED_JDK_EXACT = Set.of(
            "sun.misc.BASE64Encoder",
            "sun.misc.BASE64Decoder"
    );
    private static final String REMOVED_JAXB_PREFIX = "javax.xml.bind";
    private static final Set<String> DEPRECATED_SECURITY_BASE_CLASSES = Set.of(
            "WebSecurityConfigurerAdapter",
            "GlobalMethodSecurityConfiguration"
    );
    private static final String DEPRECATED_SECURITY_ANNOTATION = "EnableGlobalMethodSecurity";

    /**
     * Scans all {@code .java} files under {@code src/main/java} and {@code src/test/java} of {@code repoRoot}.
     */
    public List<CodeIssue> scan(Path repoRoot) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        if (!Files.isDirectory(repoRoot)) {
            throw new IllegalArgumentException("Repository path is not a directory: " + repoRoot);
        }

        List<CodeIssue> issues = new ArrayList<>();
        for (String sourceRoot : SOURCE_ROOTS) {
            Path rootDir = repoRoot.resolve(sourceRoot);
            for (Path javaFile : JavaSourceSupport.collectJavaFiles(rootDir)) {
                issues.addAll(scanFile(repoRoot, javaFile));
            }
        }
        return List.copyOf(issues);
    }

    /**
     * Parses a single {@code .java} file and returns all detected {@link CodeIssue}s.
     */
    public List<CodeIssue> scanFile(Path repoRoot, Path javaFile) {
        Objects.requireNonNull(repoRoot, "repoRoot must not be null");
        Objects.requireNonNull(javaFile, "javaFile must not be null");

        CompilationUnit cu = JavaSourceSupport.parse(javaFile);
        String relativePath = JavaSourceSupport.relativizeUnix(repoRoot, javaFile);

        List<CodeIssue> issues = new ArrayList<>();
        cu.accept(new IssueVisitor(relativePath), issues);
        return List.copyOf(issues);
    }

    private static final class IssueVisitor extends VoidVisitorAdapter<List<CodeIssue>> {

        private final String relativePath;

        private IssueVisitor(String relativePath) {
            this.relativePath = relativePath;
        }

        @Override
        public void visit(ImportDeclaration n, List<CodeIssue> issues) {
            String name = n.getNameAsString();
            String symbol = name + (n.isAsterisk() ? ".*" : "");
            int line = lineOf(n);

            if (matchesPrefix(name, JAVAX_PREFIXES)) {
                issues.add(new CodeIssue(
                        relativePath,
                        line,
                        IssueCategory.JAVAX_NAMESPACE,
                        symbol,
                        "Replace " + symbol + " import with jakarta.* equivalent"
                ));
            } else if (isRemovedJdkApi(name)) {
                issues.add(new CodeIssue(
                        relativePath,
                        line,
                        IssueCategory.REMOVED_JDK_API,
                        symbol,
                        "Replace removed JDK 8 API " + symbol + " with a supported Java 21 / Jakarta alternative"
                ));
            }
            super.visit(n, issues);
        }

        @Override
        public void visit(ClassOrInterfaceDeclaration n, List<CodeIssue> issues) {
            for (ClassOrInterfaceType extended : n.getExtendedTypes()) {
                String simpleName = extended.getNameAsString();
                if (DEPRECATED_SECURITY_BASE_CLASSES.contains(simpleName)) {
                    issues.add(new CodeIssue(
                            relativePath,
                            lineOf(extended),
                            IssueCategory.SPRING_SECURITY_5,
                            simpleName,
                            "Replace " + simpleName + " with Spring Security 6 SecurityFilterChain / component beans"
                    ));
                }
            }
            super.visit(n, issues);
        }

        @Override
        public void visit(ClassOrInterfaceType n, List<CodeIssue> issues) {
            // Only evaluate outermost qualified type references (e.g., new sun.misc.BASE64Encoder())
            // so intermediate scope nodes (sun.misc, sun) do not trigger duplicate findings.
            boolean hasScope = n.getScope().isPresent();
            boolean isOutermostType = n.getParentNode()
                    .map(parent -> !(parent instanceof ClassOrInterfaceType))
                    .orElse(true);

            if (hasScope && isOutermostType) {
                String fqn = n.getNameWithScope();
                int line = lineOf(n);
                if (isRemovedJdkApi(fqn)) {
                    issues.add(new CodeIssue(
                            relativePath,
                            line,
                            IssueCategory.REMOVED_JDK_API,
                            fqn,
                            "Replace removed JDK 8 API " + fqn + " with a supported Java 21 / Jakarta alternative"
                    ));
                } else if (matchesPrefix(fqn, JAVAX_PREFIXES)) {
                    issues.add(new CodeIssue(
                            relativePath,
                            line,
                            IssueCategory.JAVAX_NAMESPACE,
                            fqn,
                            "Replace " + fqn + " with jakarta.* equivalent"
                    ));
                }
            }
            super.visit(n, issues);
        }

        @Override
        public void visit(MarkerAnnotationExpr n, List<CodeIssue> issues) {
            checkDeprecatedSecurityAnnotation(n, issues);
            super.visit(n, issues);
        }

        @Override
        public void visit(SingleMemberAnnotationExpr n, List<CodeIssue> issues) {
            checkDeprecatedSecurityAnnotation(n, issues);
            super.visit(n, issues);
        }

        @Override
        public void visit(NormalAnnotationExpr n, List<CodeIssue> issues) {
            checkDeprecatedSecurityAnnotation(n, issues);
            super.visit(n, issues);
        }

        private void checkDeprecatedSecurityAnnotation(AnnotationExpr annotation, List<CodeIssue> issues) {
            String name = annotation.getNameAsString();
            if (DEPRECATED_SECURITY_ANNOTATION.equals(name)
                    || name.endsWith("." + DEPRECATED_SECURITY_ANNOTATION)) {
                issues.add(new CodeIssue(
                        relativePath,
                        lineOf(annotation),
                        IssueCategory.SPRING_SECURITY_5,
                        DEPRECATED_SECURITY_ANNOTATION,
                        "Replace @" + DEPRECATED_SECURITY_ANNOTATION + " with @EnableMethodSecurity"
                ));
            }
        }

        private static boolean matchesPrefix(String symbol, List<String> prefixes) {
            for (String prefix : prefixes) {
                if (symbol.equals(prefix) || symbol.startsWith(prefix + ".")) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isRemovedJdkApi(String symbol) {
            return REMOVED_JDK_EXACT.contains(symbol)
                    || symbol.equals(REMOVED_JAXB_PREFIX)
                    || symbol.startsWith(REMOVED_JAXB_PREFIX + ".");
        }

        private static int lineOf(Node node) {
            return node.getBegin().map(pos -> pos.line).orElse(1);
        }
    }
}
