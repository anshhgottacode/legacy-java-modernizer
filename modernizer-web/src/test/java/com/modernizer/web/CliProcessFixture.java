package com.modernizer.web;

import java.nio.file.Files;
import java.nio.file.Path;

/** Synthetic subprocess used only to validate the job wrapper, never a live migration. */
public class CliProcessFixture {
    public static void main(String[] args) throws Exception {
        if (System.getenv("MODERNIZER_TOKEN") != null || System.getenv("GITHUB_TOKEN") != null
                || System.getenv("MODERNIZER_OWNER_TOKEN") != null || System.getenv("MODERNIZER_CO_ADMIN_TOKEN") != null) {
            throw new IllegalStateException("Unexpected credential");
        }
        System.out.println("Stage SCAN started");
        Thread.sleep(500);
        System.out.println("Stage REVIEW started");
        Files.writeString(Path.of("migration-report.html"), "<html>Fixture only</html>");
        System.out.println("Migration state: COMPLETED | workspace=fixture");
    }
}
