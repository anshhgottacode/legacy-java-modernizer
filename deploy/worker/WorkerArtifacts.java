import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.*;

/** Runs inside the disposable worker. Host still treats all output as untrusted. */
public class WorkerArtifacts {
    public static void main(String[] args) throws Exception {
        Path workspace;
        try (var paths = Files.list(Path.of("/work/tmp"))) {
            var candidates = paths.filter(p -> p.getFileName().toString().startsWith("modernizer-ws-")
                    && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).toList();
            if (candidates.size() != 1) throw new IOException("Expected one migration workspace");
            workspace = candidates.getFirst();
        }
        try (var zip = new ZipOutputStream(System.out)) {
            add(zip, Path.of("/work/migration-report.html"), "report.html", 2 * 1024 * 1024);
            long[] total = {0};
            int[] count = {0};
            Files.walkFileTree(workspace, new SimpleFileVisitor<>() {
                @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = dir.getFileName().toString();
                    return name.equals(".git") || name.equals("target") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (!attrs.isRegularFile()) throw new IOException("Non-regular output");
                    if (++count[0] > 10000 || attrs.size() > 16L * 1024 * 1024
                            || (total[0] += attrs.size()) > 200L * 1024 * 1024)
                        throw new IOException("Output limit exceeded");
                    add(zip, file, "source/" + workspace.relativize(file).toString(), 16 * 1024 * 1024);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }
    private static void add(ZipOutputStream zip, Path file, String name, int limit) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > limit)
            throw new IOException("Invalid output file");
        zip.putNextEntry(new ZipEntry(name));
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Output file exceeds limit");
            zip.write(bytes);
        }
        zip.closeEntry();
    }
}
