package com.modernizer.core.port;

import com.modernizer.core.model.MigrationManifest;

import java.nio.file.Path;

/**
 * Static analyzer contract implemented by Partner A ({@code modernizer-scanner})
 * and mocked in {@code modernizer-core} for independent agent development.
 */
public interface CodeScanner {

    MigrationManifest scan(Path repoPath);
}
