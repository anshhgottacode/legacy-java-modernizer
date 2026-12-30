package com.modernizer.web;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.*;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;

/** Repackages hostile worker output; never extracts guest-supplied paths on the host. */
final class ExternalArtifacts {
    static final long MAX_WIRE = 210L * 1024 * 1024;
    static final int MAX_REPORT = 2 * 1024 * 1024;
    static final String SOURCE = "migrated-source.zip", CHANGES = "changes.txt", REPORT = "migration-report.html";

    private ExternalArtifacts() {}

    static void packageInput(Path source, Path zip) throws IOException {
        try (var out = new ZipOutputStream(Files.newOutputStream(zip));
             var paths = Files.walk(source)) {
            for (Path path : paths.filter(p -> !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid input file");
                String name = relative(source, path);
                ExternalRepositoryAcquirer.validatePath(name);
                out.putNextEntry(new ZipEntry(name));
                Files.copy(path, out);
                out.closeEntry();
            }
        }
    }

    static void receive(Path wire, Path original, Path destination) throws IOException {
        if (Files.size(wire) > MAX_WIRE) throw new IOException("Worker output too large");
        Path staging = Files.createTempDirectory(destination, "output-");
        boolean success = false;
        try {
            Map<String,String> before = hashes(original), after = new TreeMap<>();
            Map<String,String> casing = new HashMap<>();
            Set<String> entries = new HashSet<>();
            byte[] report = null;
            long total = 0;
            try (var in = new ZipInputStream(Files.newInputStream(wire));
                 var out = new ZipOutputStream(Files.newOutputStream(staging.resolve(SOURCE)))) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                    String name = entry.getName();
                    if (entry.isDirectory() || !entries.add(name) || entries.size() > ExternalRepositoryAcquirer.MAX_FILES + 1)
                        throw new IOException("Invalid or duplicate worker entry");
                    if (name.equals("report.html")) {
                        report = bounded(in, MAX_REPORT);
                    } else if (name.startsWith("source/")) {
                        String path = name.substring("source/".length());
                        ExternalRepositoryAcquirer.validatePath(path);
                        ExternalRepositoryAcquirer.registerPath(path, casing);
                        for (String part : path.split("/"))
                            if (part.equalsIgnoreCase("target")) throw new IOException("Build artifact path not allowed");
                        byte[] data = bounded(in, ExternalRepositoryAcquirer.MAX_FILE_BYTES);
                        total += data.length;
                        if (total > ExternalRepositoryAcquirer.MAX_EXPANDED_BYTES) throw new IOException("Expanded output limit exceeded");
                        after.put(path, hash(data));
                        out.putNextEntry(new ZipEntry(path));
                        out.write(data);
                        out.closeEntry();
                    } else throw new IOException("Unexpected worker entry");
                    in.closeEntry();
                }
            }
            for (String path : after.keySet()) {
                for (int i = path.indexOf('/'); i >= 0; i = path.indexOf('/', i + 1))
                    if (after.containsKey(path.substring(0, i))) throw new IOException("File/directory collision");
            }
            if (report == null || report.length == 0 || !after.containsKey("pom.xml")
                    || after.keySet().stream().noneMatch(p -> p.startsWith("src/main/java/")))
                throw new IOException("Incomplete worker artifacts");
            Files.writeString(staging.resolve(REPORT), safeReport(report), StandardCharsets.UTF_8);
            StringBuilder changes = new StringBuilder("Worker output is untrusted. Changes are compared to the approved commit by SHA-256.\n");
            Set<String> all = new TreeSet<>(before.keySet()); all.addAll(after.keySet());
            for (String path : all) {
                String a = before.get(path), b = after.get(path);
                if (!Objects.equals(a,b)) changes.append(a == null ? "ADDED" : b == null ? "DELETED" : "MODIFIED")
                        .append('\t').append(path).append('\t').append(Objects.toString(a,"-"))
                        .append('\t').append(Objects.toString(b,"-")).append('\n');
            }
            Files.writeString(staging.resolve(CHANGES), changes, StandardCharsets.UTF_8);
            // Publish only a complete validated set.
            for (String name : List.of(SOURCE,CHANGES,REPORT)) Files.move(staging.resolve(name),destination.resolve(name));
            success = true;
        } finally {
            if (!success) for (String name : List.of(SOURCE,CHANGES,REPORT)) Files.deleteIfExists(destination.resolve(name));
            deleteTree(staging);
        }
    }

    private static byte[] bounded(InputStream in, int limit) throws IOException {
        byte[] data = in.readNBytes(limit + 1);
        if (data.length > limit) throw new IOException("Worker entry exceeds byte limit");
        return data;
    }

    private static String safeReport(byte[] report) throws IOException {
        StringBuilder text = new StringBuilder();
        new ParserDelegator().parse(new StringReader(new String(report, StandardCharsets.UTF_8)),
                new HTMLEditorKit.ParserCallback() {
                    @Override public void handleText(char[] data, int pos) { text.append(data).append('\n'); }
                }, true);
        return "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><title>Isolated migration report</title>"
                + "<h1>Isolated migration report</h1><p>Untrusted worker evidence; active markup removed.</p><pre>"
                + text.toString().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;") + "</pre></html>";
    }

    private static Map<String,String> hashes(Path root) throws IOException {
        Map<String,String> result = new TreeMap<>();
        try (var files = Files.walk(root)) {
            for (Path p : files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList())
                result.put(relative(root,p), hash(Files.readAllBytes(p)));
        }
        return result;
    }
    private static String relative(Path parent, Path path) { return parent.relativize(path).toString().replace('\\','/'); }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (var paths = Files.walk(root)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
