package com.modernizer.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalArtifactsTest {
    @TempDir Path temp;
    private Path wire(Map<String,String> entries) throws IOException {
        Path p = Files.createTempFile(temp,"wire",".zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(p))) {
            for (var e:entries.entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return p;
    }
    private Map<String,String> good() {
        var entries = new LinkedHashMap<String,String>();
        entries.put("report.html","<html><script>alert(1)</script><p>Migration result &lt;script&gt;</p><img src='https://example.com'></html>");
        entries.put("source/pom.xml","new");
        entries.put("source/src/main/java/App.java","class App {}");
        return entries;
    }
    @Test void repackagesAndSanitizesAndCompares() throws Exception {
        Path original=Files.createDirectory(temp.resolve("original")), result=Files.createDirectory(temp.resolve("result"));
        Files.writeString(original.resolve("pom.xml"),"old");
        Files.writeString(original.resolve("removed.txt"),"old");
        ExternalArtifacts.receive(wire(good()),original,result);
        String report=Files.readString(result.resolve(ExternalArtifacts.REPORT));
        assertTrue(report.contains("Migration result"));
        assertFalse(report.contains("<script>")); assertFalse(report.contains("<img")); assertFalse(report.contains("https://example.com"));
        String changes=Files.readString(result.resolve(ExternalArtifacts.CHANGES));
        assertTrue(changes.contains("MODIFIED\tpom.xml")); assertTrue(changes.contains("DELETED\tremoved.txt"));
        assertTrue(changes.contains("ADDED\tsrc/main/java/App.java"));
        try(var zip=new ZipFile(result.resolve(ExternalArtifacts.SOURCE).toFile())) {
            assertNotNull(zip.getEntry("pom.xml")); assertNull(zip.getEntry("report.html"));
        }
    }
    @Test void rejectsTraversalCaseCollisionGitAndUnexpectedEntries() throws Exception {
        Path original=Files.createDirectory(temp.resolve("original")), result=Files.createDirectory(temp.resolve("result"));
        for(String bad:List.of("source/../escape","source/C:/evil","source/POM.xml","source/.git/config",
                "source/target/file","source/src/main/java/App.java/nested","unknown")) {
            var entries=good(); entries.put(bad,"bad");
            assertThrows(IOException.class,()->ExternalArtifacts.receive(wire(entries),original,result),bad);
            try(var files=Files.list(result)){ assertEquals(0,files.count()); }
        }
    }
    @Test void rejectsOversizedAndIncompleteOutput() throws Exception {
        Path original=Files.createDirectory(temp.resolve("original")), result=Files.createDirectory(temp.resolve("result"));
        var entries=good(); entries.put("report.html","x".repeat(ExternalArtifacts.MAX_REPORT+1));
        assertThrows(IOException.class,()->ExternalArtifacts.receive(wire(entries),original,result));
        entries.clear(); entries.put("source/pom.xml","new");
        assertThrows(IOException.class,()->ExternalArtifacts.receive(wire(entries),original,result));
    }
}
