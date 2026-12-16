package com.modernizer.sandbox;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DockerImageManagerTest {

    @Test
    void mapsSupportedJavaVersionsToAdr006Images() {
        assertEquals("maven:3.9-eclipse-temurin-8", DockerImageManager.imageForJavaVersion(8));
        assertEquals("maven:3.9-eclipse-temurin-21", DockerImageManager.imageForJavaVersion(21));
        assertThrows(IllegalArgumentException.class, () -> DockerImageManager.imageForJavaVersion(17));
    }

    @Test
    void ensuresRequiredJdk8AndJdk21ImagesArePresentInLocalDocker() throws IOException {
        try (DockerImageManager manager = DockerImageManager.createDefault()) {
            Assumptions.assumeTrue(
                    manager.isDaemonReachable(),
                    "Skipping Docker daemon test: Docker Engine not reachable"
            );

            manager.ensureRequiredImages();

            assertTrue(manager.isImagePresent(DockerImageManager.JDK_8_IMAGE));
            assertTrue(manager.isImagePresent(DockerImageManager.JDK_21_IMAGE));
        }
    }
}
