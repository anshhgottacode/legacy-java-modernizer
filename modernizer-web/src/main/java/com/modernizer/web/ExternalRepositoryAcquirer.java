package com.modernizer.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Fetches a pinned, public GitHub tree as data, never invoking Git or Maven.
 * The job runner must not execute this source on the host.
 */
final class ExternalRepositoryAcquirer {
    static final int MAX_ARCHIVE_BYTES = 50 * 1024 * 1024;
    static final int MAX_EXPANDED_BYTES = 200 * 1024 * 1024;
    static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    static final int MAX_FILES = 10_000;
    private static final int MAX_METADATA = 8 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Fetch fetch;

    @FunctionalInterface
    interface Fetch {
        byte[] get(URI uri, int limit) throws IOException, InterruptedException;
    }

    ExternalRepositoryAcquirer() { this(new BoundedGithubHttp()::get); }
    ExternalRepositoryAcquirer(Fetch fetch) { this.fetch = Objects.requireNonNull(fetch); }

    record Blob(String sha, long size) {}

    record Source(Path directory) implements AutoCloseable {
        @Override public void close() throws IOException { deleteTree(directory); }
    }

    Source acquire(MigrationJobs.Request request, Path trustedParent) throws IOException, InterruptedException {
        if (!MigrationJobs.valid(request) || !request.isExternal()) throw new IllegalArgumentException("External scope required.");
        String identity = request.repositoryUrl().substring("https://github.com/".length());
        String sha = request.commitSha();
        String api = "https://api.github.com/repos/" + identity;
        JsonNode repository = json(api, MAX_METADATA);
        if (!repository.path("private").isBoolean() || repository.path("private").asBoolean()
                || !"public".equals(repository.path("visibility").asText())
                || !identity.equalsIgnoreCase(repository.path("full_name").asText()))
            throw rejected("Repository must be public and match the approved identity.");
        JsonNode commit = json(api + "/git/commits/" + sha, MAX_METADATA);
        if (!sha.equals(commit.path("sha").asText())) throw rejected("Approved commit not found.");
        String treeSha = ExternalRepository.canonicalSha(commit.path("tree").path("sha").asText());
        if (treeSha == null) throw rejected("Invalid commit tree.");
        JsonNode tree = json(api + "/git/trees/" + treeSha + "?recursive=1", MAX_METADATA);
        if (!treeSha.equals(tree.path("sha").asText())) throw rejected("Commit tree mismatch.");
        Map<String, Blob> blobs = validateTree(tree);
        byte[] archive = fetch.get(URI.create("https://codeload.github.com/" + identity + "/zip/" + sha), MAX_ARCHIVE_BYTES);
        if (archive.length > MAX_ARCHIVE_BYTES) throw rejected("Archive exceeds download limit.");

        // Only called with an operator-controlled, job-specific parent; never a user path.
        Path parent = trustedParent.toRealPath(LinkOption.NOFOLLOW_LINKS);
        if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) throw rejected("Invalid workspace parent.");
        Path directory = Files.createTempDirectory(parent, "external-");
        boolean success = false;
        try {
            String repoName = identity.substring(identity.indexOf('/') + 1);
            extract(archive, repoName + "-" + sha, blobs, directory);
            verifyCompatibility(directory, blobs.keySet());
            success = true;
            return new Source(directory);
        } finally {
            if (!success) deleteTree(directory);
        }
    }

    private JsonNode json(String url, int limit) throws IOException, InterruptedException {
        byte[] bytes = fetch.get(URI.create(url), limit);
        if (bytes.length > limit) throw rejected("GitHub metadata exceeds limit.");
        JsonNode result = JSON.readTree(bytes);
        if (result == null || !result.isObject()) throw rejected("Invalid GitHub response.");
        return result;
    }

    static Map<String, Blob> validateTree(JsonNode tree) throws IOException {
        if (!tree.path("truncated").isBoolean() || tree.path("truncated").asBoolean()
                || !tree.path("tree").isArray()) throw rejected("Incomplete GitHub tree.");
        Map<String, Blob> blobs = new LinkedHashMap<>();
        Map<String, String> casing = new HashMap<>();
        Set<String> directories = new HashSet<>();
        Set<String> declaredPaths = new HashSet<>();
        long total = 0;
        for (JsonNode entry : tree.path("tree")) {
            if (declaredPaths.size() >= MAX_FILES * 2) throw rejected("Too many tree entries.");
            String path = entry.path("path").asText();
            validatePath(path);
            if (!declaredPaths.add(path)) throw rejected("Duplicate tree path.");
            registerPath(path, casing);
            String mode = entry.path("mode").asText(), type = entry.path("type").asText();
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1))
                directories.add(path.substring(0, slash));
            if ("040000".equals(mode) && "tree".equals(type)) {
                directories.add(path);
                continue;
            }
            if (!("100644".equals(mode) || "100755".equals(mode)) || !"blob".equals(type))
                throw rejected("Links, submodules and special Git entries are unsupported.");
            if (blobs.size() >= MAX_FILES) throw rejected("Too many repository files.");
            JsonNode sizeNode = entry.path("size");
            long size = sizeNode.asLong(-1);
            String sha = ExternalRepository.canonicalSha(entry.path("sha").asText());
            if (!sizeNode.isIntegralNumber() || !sizeNode.canConvertToLong() || size < 0
                    || size > MAX_FILE_BYTES || sha == null) throw rejected("Invalid or oversized file.");
            total += size;
            if (total > MAX_EXPANDED_BYTES) throw rejected("Repository exceeds expanded size limit.");
            blobs.put(path, new Blob(sha, size));
        }
        if (blobs.isEmpty() || directories.stream().anyMatch(blobs::containsKey))
            throw rejected("Conflicting or empty Git tree.");
        return Map.copyOf(blobs);
    }

    static void validatePath(String path) throws IOException {
        if (path.isEmpty() || path.length() > 220) throw rejected("Unsupported repository path.");
        String[] parts = path.split("/", -1);
        if (parts.length > 20) throw rejected("Repository path too deep.");
        for (String part : parts) {
            String folded = part.toLowerCase(Locale.ROOT);
            String stem = folded.split("\\.", -1)[0];
            if (!part.matches("[A-Za-z0-9._+@() -]{1,100}") || part.startsWith(" ") || part.endsWith(" ")
                    || part.endsWith(".") || folded.equals(".git") || folded.equals(".gitmodules")
                    || stem.matches("con|prn|aux|nul|com[1-9]|lpt[1-9]"))
                throw rejected("Unsafe or unsupported repository path.");
        }
        String folded = path.toLowerCase(Locale.ROOT);
        if (folded.equals(".mvn/extensions.xml") || folded.equals(".mvn/maven.config")
                || folded.equals(".mvn/jvm.config")) throw rejected("Custom Maven startup configuration is unsupported.");
    }

    static void registerPath(String path, Map<String, String> casing) throws IOException {
        String prefix = "";
        for (String part : path.split("/")) {
            prefix = prefix.isEmpty() ? part : prefix + "/" + part;
            String previous = casing.putIfAbsent(prefix.toLowerCase(Locale.ROOT), prefix);
            if (previous != null && !previous.equals(prefix)) throw rejected("Case-colliding paths.");
        }
    }

    static void extract(byte[] archive, String expectedRoot, Map<String, Blob> blobs, Path directory) throws IOException {
        Set<String> files = new HashSet<>(), dirs = new HashSet<>(), permittedDirs = new HashSet<>();
        for (String path : blobs.keySet()) {
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1))
                permittedDirs.add(path.substring(0, slash));
        }
        long total = 0;
        String rootName = null;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash <= 0 || !name.substring(0, slash).equalsIgnoreCase(expectedRoot))
                    throw rejected("Archive root does not match the approved commit.");
                if (rootName == null) rootName = name.substring(0, slash);
                if (!name.startsWith(rootName + "/")) throw rejected("Inconsistent archive roots.");
                String path = name.substring(slash + 1);
                if (entry.isDirectory()) {
                    if (!path.isEmpty()) {
                        path = path.substring(0, path.length() - 1);
                        validatePath(path);
                        if (!permittedDirs.contains(path)) throw rejected("Unexpected archive directory.");
                    }
                    if (!dirs.add(path) || zip.read() != -1) throw rejected("Invalid archive directory.");
                    continue;
                }
                validatePath(path);
                Blob blob = blobs.get(path);
                if (blob == null || !files.add(path)) throw rejected("Unexpected or duplicate archive file.");
                Path destination = directory.resolve(path).normalize();
                if (!destination.startsWith(directory)) throw rejected("Archive path escapes workspace.");
                Files.createDirectories(destination.getParent());
                MessageDigest digest = sha1();
                digest.update(("blob " + blob.size()).getBytes(StandardCharsets.US_ASCII));
                digest.update((byte) 0);
                long count = 0;
                byte[] buffer = new byte[8192];
                try (OutputStream out = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    for (int n; (n = zip.read(buffer)) != -1;) {
                        count += n;
                        total += n;
                        if (count > blob.size() || total > MAX_EXPANDED_BYTES) throw rejected("Archive expansion exceeds approved tree.");
                        digest.update(buffer, 0, n);
                        out.write(buffer, 0, n);
                    }
                }
                if (count != blob.size() || !HexFormat.of().formatHex(digest.digest()).equals(blob.sha()))
                    throw rejected("Archive file differs from approved Git blob.");
                try (InputStream in = Files.newInputStream(destination)) {
                    String prefix = new String(in.readNBytes(128), StandardCharsets.US_ASCII);
                    if (prefix.startsWith("version https://git-lfs.github.com/spec/v1"))
                        throw rejected("Git LFS content is unsupported.");
                }
            }
        }
        if (!files.equals(blobs.keySet())) throw rejected("Archive does not contain the complete approved tree.");
    }

    private static MessageDigest sha1() {
        try { return MessageDigest.getInstance("SHA-1"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    static void verifyCompatibility(Path directory, Set<String> paths) throws IOException {
        if (!paths.contains("pom.xml") || paths.stream().noneMatch(p -> p.startsWith("src/main/java/") && p.endsWith(".java"))
                || paths.stream().noneMatch(p -> p.startsWith("src/test/java/") && p.endsWith(".java")))
            throw rejected("Expected a root Maven project with Java source and tests.");
        if (Files.size(directory.resolve("pom.xml")) > 512 * 1024) throw rejected("POM exceeds size limit.");
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("jdk.xml.maxElementDepth", "64");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var document = factory.newDocumentBuilder().parse(directory.resolve("pom.xml").toFile());
            var project = document.getDocumentElement();
            if (!"project".equals(project.getTagName()) || project.getElementsByTagName("modules").getLength() != 0)
                throw rejected("Only single-module Maven projects are supported.");
            var parent = directChild(project, "parent");
            var properties = directChild(project, "properties");
            String version = text(parent, "version");
            String java = text(properties, "java.version");
            if (java.isBlank()) java = text(properties, "maven.compiler.source");
            if (!"org.springframework.boot".equals(text(parent, "groupId"))
                    || !"spring-boot-starter-parent".equals(text(parent, "artifactId"))
                    || !version.matches("2\\.[0-9]+\\.[0-9]+(?:[.-][A-Za-z0-9]+)*")
                    || !Set.of("8", "1.8").contains(java)
                    || "pom".equals(text(project, "packaging"))) throw rejected("Expected Java 8 / Spring Boot 2.x parent.");
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw rejected("POM could not be parsed safely.");
        }
    }

    private static org.w3c.dom.Element directChild(org.w3c.dom.Element node, String name) {
        if (node == null) return null;
        for (var child = node.getFirstChild(); child != null; child = child.getNextSibling())
            if (child instanceof org.w3c.dom.Element element && name.equals(element.getTagName())) return element;
        return null;
    }

    private static String text(org.w3c.dom.Element node, String name) {
        var child = directChild(node, name);
        return child == null ? "" : child.getTextContent().trim();
    }

    private static IOException rejected(String reason) { return new IOException(reason); }

    private static void deleteTree(Path path) throws IOException {
        try (var files = Files.walk(path)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }
}
