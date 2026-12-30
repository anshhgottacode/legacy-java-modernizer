package com.modernizer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.nio.file.*;
import java.util.zip.ZipInputStream;
import java.io.ByteArrayInputStream;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfSystemProperty(named="modernizer.live.external-api",matches="true")
class ExternalApiLiveTest {
    @TempDir Path temp;
    @Test void realGrantToWorkerToScopedDownloads() throws Exception {
        String image=System.getProperty("modernizer.external.image"), sha=System.getProperty("modernizer.external.sha");
        var request=new MigrationJobs.Request(null,"openrewrite-only",0,"external","https://github.com/spring-projects/spring-petclinic",sha);
        assertTrue(MigrationJobs.valid(request));
        Path root=temp.resolve("root");
        Files.createDirectories(root.resolve("benchmark-repos"));
        Path jar=root.resolve("modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar");
        Files.createDirectories(jar.getParent()); Files.createFile(jar);
        var jobs=new MigrationJobs(root.toString(),temp.resolve("jobs").toString(),45,image);
        var auth=new DemoAuthorization(DemoAuthorizationTest.OWNER,DemoAuthorizationTest.PARTNER);
        var mvc=MockMvcBuilders.standaloneSetup(new MigrationController(jobs,auth,"http://127.0.0.1:5173")).build();
        var json=new ObjectMapper();
        try {
            auth.open(DemoAuthorizationTest.OWNER,new DemoAuthorization.WindowRequest(120,1));
            var grant=auth.issue(DemoAuthorizationTest.OWNER,request);
            String body=json.writeValueAsString(request);
            var result=mvc.perform(post("/api/jobs").header("Authorization","Bearer "+grant.token())
                    .contentType("application/json").content(body)).andExpect(status().isAccepted()).andReturn();
            var started=json.readTree(result.getResponse().getContentAsString());
            String id=started.path("job").path("id").asText(), key=started.path("readToken").asText();
            mvc.perform(get("/api/jobs/"+id+"/artifacts/source").header("Authorization","Bearer "+grant.token()))
                    .andExpect(status().isUnauthorized());
            long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(47);
            MigrationJobs.Snapshot done;
            int printed=0;
            do {
                Thread.sleep(2000);
                done=jobs.get(java.util.UUID.fromString(id)).orElseThrow();
                if (done.logs().size()!=printed) { for (String line:done.logs().subList(Math.min(printed,done.logs().size()),done.logs().size())) System.out.println(line); printed=done.logs().size(); }
            } while (java.util.Set.of("RUNNING","QUEUED").contains(done.status()) && System.nanoTime()<deadline);
            assertEquals("COMPLETED",done.status(),String.join("\n",done.logs()));
            assertTrue(done.reportAvailable() && done.sourceAvailable() && done.changesAvailable());
            assertTrue(done.logs().stream().anyMatch(l->l.contains("41/41 -> 41/41")));
            assertEquals(0,auth.state(DemoAuthorizationTest.OWNER).remainingRuns());
            mvc.perform(get("/api/jobs/"+id+"/report").header("Authorization","Bearer "+key)).andExpect(status().isOk());
            mvc.perform(get("/api/jobs/"+id+"/artifacts/changes").header("Authorization","Bearer "+key))
                    .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("MODIFIED\tpom.xml")));
            byte[] zip=mvc.perform(get("/api/jobs/"+id+"/artifacts/source").header("Authorization","Bearer "+key))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            boolean pom=false;
            try(var in=new ZipInputStream(new ByteArrayInputStream(zip))) {
                for(var entry=in.getNextEntry();entry!=null;entry=in.getNextEntry()) {
                    assertFalse(entry.getName().contains(".git/") || entry.getName().contains("target/"));
                    if(entry.getName().equals("pom.xml")) {
                        String text=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                        assertTrue(text.contains("<java.version>21</java.version>"),text);
                        assertTrue(text.matches("(?s).*<artifactId>spring-boot-starter-parent</artifactId>\\s*<version>3\\.4\\.[^<]+</version>.*"),text);
                        pom=true;
                    }
                }
            }
            assertTrue(pom,"Migrated POM must be in archive");
            new ExternalWorker(image).checkReady(); // confirms no labelled container remains
        } finally { jobs.stop(); }
    }
}
