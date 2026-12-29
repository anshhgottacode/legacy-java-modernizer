package com.modernizer.agents.reviewer;

import com.modernizer.core.model.MigrationManifest;

import java.nio.file.Path;

/**
 * Port for verifying post-migration test integrity against a baseline {@link MigrationManifest}.
 * Partner A's {@code AstIntegrityChecker} adapts into this interface once merged.
 */
@FunctionalInterface
public interface TestIntegrityChecker {
    TestIntegrityReport inspect(Path repoPath, MigrationManifest manifest);
}
