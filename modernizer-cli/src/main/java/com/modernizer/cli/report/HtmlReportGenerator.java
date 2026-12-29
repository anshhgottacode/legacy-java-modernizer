package com.modernizer.cli.report;

import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Renders standalone HTML migration reports using Thymeleaf without requiring a web server.
 */
public class HtmlReportGenerator {

    private static final String TEMPLATE_NAME = "migration-report";

    private final TemplateEngine templateEngine;

    public HtmlReportGenerator() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);

        this.templateEngine = new TemplateEngine();
        this.templateEngine.setTemplateResolver(resolver);
    }

    /**
     * Renders {@code metrics} into a standalone HTML document string.
     */
    public String render(MigrationMetrics metrics) {
        Objects.requireNonNull(metrics, "metrics must not be null");
        Context context = new Context(Locale.ROOT);
        context.setVariable("metrics", metrics);
        return templateEngine.process(TEMPLATE_NAME, context);
    }

    /**
     * Writes the rendered HTML report to {@code outputPath} (creating parent directories if needed).
     */
    public Path writeReport(MigrationMetrics metrics, Path outputPath) {
        Objects.requireNonNull(outputPath, "outputPath must not be null");
        Path normalized = outputPath.toAbsolutePath().normalize();
        String html = render(metrics);
        try {
            if (normalized.getParent() != null) {
                Files.createDirectories(normalized.getParent());
            }
            Files.writeString(normalized, html, StandardCharsets.UTF_8);
            return normalized;
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to write HTML migration report to " + normalized, ex);
        }
    }
}
