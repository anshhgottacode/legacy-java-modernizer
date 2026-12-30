package com.modernizer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

import static org.junit.jupiter.api.Assertions.*;

class ExternalRepositoryAcquirerTest {
    static final String SHA = ExternalRepositoryTest.SHA, TREE = "2".repeat(40);
    static final String API = "https://api.github.com/repos/example/legacy-app";
    static final String ARCHIVE = "https://codeload.github.com/example/legacy-app/zip/" + SHA;
    static final String ROOT = "legacy-app-" + SHA + "/";
    static final String POM = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId><version>2.7.18</version></parent>
              <properties><java.version>1.8</java.version></properties>
            </project>
            """;
    static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path parent;

    @Test void acquiresExactPublicCommitAndRemovesWorkspaceOnClose() throws Exception {
        var files = files(POM);
        var responses = responses(files);
        List<String> requests = new ArrayList<>();
        var acquirer = new ExternalRepositoryAcquirer((uri, limit) -> {
            requests.add(uri.toString());
            assertNotNull(responses.get(uri.toString()));
            return responses.get(uri.toString());
        });
        Path source;
        try (var acquisition = acquirer.acquire(request(), parent)) {
            source = acquisition.directory();
            for (var file : files.entrySet())
                assertEquals(file.getValue(), Files.readString(source.resolve(file.getKey())));
            assertFalse(Files.exists(source.resolve(".git")));
        }
        assertFalse(Files.exists(source));
        assertEquals(List.of(API, API + "/git/commits/" + SHA, API + "/git/trees/" + TREE + "?recursive=1", ARCHIVE), requests);
    }

    @Test void rejectsPrivateRepositoryAndWrongCommitBeforeDownload() throws Exception {
        var original = responses(files(POM));
        var bad = new HashMap<>(original);
        bad.put(API, bytes("{\"full_name\":\"example/legacy-app\",\"private\":true,\"visibility\":\"private\"}"));
        reject(bad);
        bad = new HashMap<>(original);
        bad.put(API + "/git/commits/" + SHA, bytes("{\"sha\":\"" + TREE + "\"}"));
        reject(bad);
        bad = new HashMap<>(original);
        bad.put(API, bytes("{\"full_name\":\"someone/else\",\"private\":false,\"visibility\":\"public\"}"));
        reject(bad);
    }

    @Test void rejectsLinksSubmodulesTraversalAndCaseCollisionsBeforeArchive() throws Exception {
        for (String path : List.of("../x", "/x", "src/../../x", "src//x", ".git/config", "src/.GIT/config",
                "con.txt", "src/NUL", "foo:bar", "src\\file", "foo.", ".mvn/extensions.xml",
                ".mvn/maven.config", ".gitmodules", "a/~x")) {
            ObjectNode tree = tree(files(POM));
            add(tree, path, "100644", "blob", "x");
            assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(tree), path);
        }
        var symlink = tree(files(POM));
        add(symlink, "link", "120000", "blob", "../outside");
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(symlink));
        var submodule = tree(files(POM));
        add(submodule, "sub", "160000", "commit", "x");
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(submodule));
        var collision = tree(files(POM));
        add(collision, "SRC/readme.txt", "100644", "blob", "x");
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(collision));
        var conflict = tree(files(POM));
        add(conflict, "src", "100644", "blob", "x");
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(conflict));
    }

    @Test void rejectsTruncatedAndOversizedTrees() throws Exception {
        var truncated = tree(files(POM));
        truncated.put("truncated", true);
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(truncated));
        var big = tree(files(POM));
        ((ObjectNode) big.withArray("tree").get(0)).put("size", ExternalRepositoryAcquirer.MAX_FILE_BYTES + 1L);
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(big));
        var total = tree(files(POM));
        for (int i = 0; i < 13; i++) {
            add(total, "large-" + i, "100644", "blob", "x");
            ((ObjectNode) total.withArray("tree").get(total.withArray("tree").size() - 1))
                    .put("size", ExternalRepositoryAcquirer.MAX_FILE_BYTES);
        }
        assertThrows(IOException.class, () -> ExternalRepositoryAcquirer.validateTree(total));
    }

    @Test void rejectsTamperedMissingUnexpectedAndExpandedArchiveFilesWithCleanup() throws Exception {
        Map<String, String> originals = files(POM);
        for (Map<String, String> tampered : List.of(
                changed(originals, "pom.xml", "x".repeat(POM.length())),
                changed(originals, "pom.xml", POM + "extra"),
                changed(originals, "../outside.txt", "x"),
                changed(originals, "unapproved.txt", "x"),
                changed(originals, "src/main/java/App.java", null))) {
            var bad = responses(originals);
            bad.put(ARCHIVE, zip(tampered));
            reject(bad);
        }
        assertFalse(Files.exists(parent.resolve("outside.txt")));
    }

    @Test void rejectsUnsupportedPomAndLfsPointerWithCleanup() throws Exception {
        for (String pom : List.of("<project/>", POM.replace("1.8", "17"),
                POM.replace("</project>", "<modules><module>sub</module></modules></project>"),
                "<!DOCTYPE project SYSTEM 'file:///etc/passwd'>" + POM)) {
            reject(responses(files(pom)));
        }
        reject(responses(changed(files(POM), "lfs.dat", "version https://git-lfs.github.com/spec/v1\n")));
    }

    @Test void boundedTransportCancelsOversizedBodyAndRefusesOtherHosts() throws Exception {
        var body = new BoundedGithubHttp.LimitedBody(3);
        class Subscription implements Flow.Subscription {
            boolean cancelled;
            public void request(long n) {}
            public void cancel() { cancelled = true; }
        }
        var subscription = new Subscription();
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.wrap(new byte[]{1,2})));
        body.onNext(List.of(ByteBuffer.wrap(new byte[]{3,4})));
        assertTrue(subscription.cancelled);
        assertThrows(ExecutionException.class, () -> body.getBody().toCompletableFuture().get());
        var good = new BoundedGithubHttp.LimitedBody(3);
        good.onSubscribe(new Subscription());
        good.onNext(List.of(ByteBuffer.wrap(new byte[]{1,2,3})));
        good.onComplete();
        assertArrayEquals(new byte[]{1,2,3}, good.getBody().toCompletableFuture().get());
        var transport = new BoundedGithubHttp();
        for (String url : List.of("https://169.254.169.254/latest", "http://api.github.com/repos/x/y",
                "https://api.github.com:443/repos/x/y", "https://user@api.github.com/repos/x/y",
                "https://api.github.com.evil.test/repos/x/y"))
            assertThrows(IOException.class, () -> transport.get(URI.create(url), 32));
    }

    private void reject(Map<String, byte[]> responses) throws Exception {
        var acquirer = new ExternalRepositoryAcquirer((uri, limit) -> {
            byte[] result = responses.get(uri.toString());
            if (result == null) throw new IOException("Unexpected endpoint");
            return result;
        });
        assertThrows(IOException.class, () -> acquirer.acquire(request(), parent));
        try (var children = Files.list(parent)) { assertEquals(0, children.count()); }
    }

    static MigrationJobs.Request request() { return ExternalRepositoryTest.external(ExternalRepositoryTest.URL, SHA); }
    static Map<String, String> files(String pom) {
        return new LinkedHashMap<>(Map.of("pom.xml", pom, "src/main/java/App.java", "class App {}",
                "src/test/java/AppTest.java", "class AppTest {}"));
    }
    static Map<String, String> changed(Map<String, String> files, String path, String value) {
        var changed = new LinkedHashMap<>(files);
        if (value == null) changed.remove(path); else changed.put(path, value);
        return changed;
    }
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static Map<String, byte[]> responses(Map<String, String> files) throws Exception {
        return new HashMap<>(Map.of(API, bytes("{\"full_name\":\"example/legacy-app\",\"private\":false,\"visibility\":\"public\"}"),
                API + "/git/commits/" + SHA, bytes("{\"sha\":\"" + SHA + "\",\"tree\":{\"sha\":\"" + TREE + "\"}}"),
                API + "/git/trees/" + TREE + "?recursive=1", JSON.writeValueAsBytes(tree(files)), ARCHIVE, zip(files)));
    }
    static ObjectNode tree(Map<String, String> files) throws Exception {
        ObjectNode tree = JSON.createObjectNode().put("sha", TREE).put("truncated", false);
        tree.putArray("tree");
        for (var file : files.entrySet()) add(tree, file.getKey(), "100644", "blob", file.getValue());
        return tree;
    }
    static void add(ObjectNode tree, String path, String mode, String type, String content) throws Exception {
        byte[] data = bytes(content);
        var digest = MessageDigest.getInstance("SHA-1");
        digest.update(bytes("blob " + data.length));
        digest.update((byte) 0);
        digest.update(data);
        tree.withArray("tree").addObject().put("path", path).put("mode", mode).put("type", type)
                .put("sha", HexFormat.of().formatHex(digest.digest())).put("size", data.length);
    }
    static byte[] zip(Map<String, String> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(ROOT + file.getKey()));
                zip.write(bytes(file.getValue()));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
