package com.modernizer.scanner;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.modernizer.core.model.MigrationManifest;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Serializes {@link MigrationManifest} scan results to formatted JSON and provides
 * a lightweight CLI entry point for inspecting legacy repositories.
 */
public final class ScannerReportCli {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private ScannerReportCli() {
    }

    public static String toJson(MigrationManifest manifest) {
        Objects.requireNonNull(manifest, "manifest must not be null");
        try {
            return OBJECT_MAPPER.writeValueAsString(manifest);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize MigrationManifest to JSON", ex);
        }
    }

    public static void main(String[] args) {
        Path target = args.length > 0 ? Path.of(args[0]) : Path.of("benchmark-repos/legacy-employee-crud");
        MigrationManifest manifest = new JavaParserCodeScanner().scan(target);
        System.out.println(toJson(manifest));
    }
}
