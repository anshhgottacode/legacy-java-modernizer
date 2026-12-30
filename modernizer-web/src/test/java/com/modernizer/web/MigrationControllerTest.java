package com.modernizer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MigrationControllerTest {
    private static final String OWNER = DemoAuthorizationTest.OWNER, PARTNER = DemoAuthorizationTest.PARTNER;
    private static final MigrationJobs.Request REQUEST = DemoAuthorizationTest.REQUEST;
    private static final String RUN = "{\"repository\":\"spring-petclinic\",\"mode\":\"hybrid\",\"maxRetries\":3}";
    private static final String WINDOW = "{\"minutes\":120,\"maxRuns\":3}";

    @TempDir Path temp;

    @Test void externalRequestIsScopedButCannotReachHostExecution() throws Exception {
        var root = temp.resolve("root");
        Files.createDirectories(root.resolve("benchmark-repos"));
        var jar = root.resolve("modernizer-cli/target/modernizer-cli-0.1.0-SNAPSHOT.jar");
        Files.createDirectories(jar.getParent());
        Files.createFile(jar);
        Path work = temp.resolve("jobs");
        MigrationJobs jobs = new MigrationJobs(root.toString(), work.toString(), 45);
        var auth = new DemoAuthorization(OWNER, PARTNER);
        try {
            assertTrue(jobs.ready(), "Benchmark runner is otherwise configured");
            // Readiness must never claim the unverified external worker is available.
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new MigrationController(jobs, auth, "https://example.com")).build();
            var request = ExternalRepositoryTest.external(ExternalRepositoryTest.URL, ExternalRepositoryTest.SHA);
            String external = new ObjectMapper().writeValueAsString(request);
            mvc.perform(post("/api/admin/window").header("Authorization", "Bearer " + OWNER)
                    .contentType("application/json").content(WINDOW)).andExpect(status().isOk());
            var health = mvc.perform(get("/api/health")).andExpect(status().isOk()).andReturn();
            var readiness = new ObjectMapper().readTree(health.getResponse().getContentAsString());
            assertTrue(readiness.get("ready").asBoolean());
            assertFalse(readiness.get("externalReady").asBoolean());
            mvc.perform(post("/api/admin/grants").header("Authorization", "Bearer " + PARTNER)
                    .contentType("application/json").content(external)).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/grants").header("Authorization", "Bearer " + OWNER)
                    .contentType("application/json").content(external.replace(request.commitSha(), "main")))
                    .andExpect(status().isBadRequest());
            var issued = mvc.perform(post("/api/admin/grants").header("Authorization", "Bearer " + OWNER)
                    .contentType("application/json").content(external))
                    .andExpect(status().isCreated())
                    .andReturn();
            var grantedScope = new ObjectMapper().readTree(issued.getResponse().getContentAsString()).get("request");
            assertEquals(request.repositoryUrl(), grantedScope.get("repositoryUrl").asText());
            assertEquals(request.commitSha(), grantedScope.get("commitSha").asText());
            String grant = new ObjectMapper().readTree(issued.getResponse().getContentAsString()).get("token").asText();
            mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + grant)
                    .contentType("application/json").content(external.replace(request.commitSha(), "1".repeat(40))))
                    .andExpect(status().isForbidden());
            for (int i = 0; i < 2; i++) {
                mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + grant)
                        .contentType("application/json").content(external)).andExpect(status().isServiceUnavailable());
            }
            assertEquals(3, auth.state(OWNER).remainingRuns());
            assertEquals(1, auth.state(OWNER).reservedRuns());
            assertFalse(Files.exists(work), "Rejected external job must not create a workspace");
        } finally {
            jobs.stop();
        }
    }

    @Test void ownerControlsWindowAndGrantIsSingleUseWithScopedReadAccess() throws Exception {
        MigrationJobs jobs = mock(MigrationJobs.class);
        var auth = new DemoAuthorization(OWNER, PARTNER);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new MigrationController(jobs, auth, "https://example.com")).build();
        mvc.perform(post("/api/admin/window").header("Authorization", "Bearer " + PARTNER)
                .contentType("application/json").content(WINDOW)).andExpect(status().isForbidden());
        mvc.perform(post("/api/jobs").contentType("application/json").content(RUN)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/window").header("Authorization", "Bearer " + OWNER)
                .contentType("application/json").content(WINDOW)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/grants").header("Authorization", "Bearer " + OWNER)
                .contentType("application/json").content("{\"repository\":\"../bad\",\"mode\":\"hybrid\",\"maxRetries\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + OWNER)
                .contentType("application/json").content(RUN)).andExpect(status().isUnauthorized());
        var issued = mvc.perform(post("/api/admin/grants").header("Authorization", "Bearer " + OWNER)
                .contentType("application/json").content(RUN)).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        String grant = new ObjectMapper().readTree(issued.getResponse().getContentAsString()).get("token").asText();
        UUID id = UUID.randomUUID();
        var snapshot = new MigrationJobs.Snapshot(id, REQUEST.repository(), REQUEST.mode(), "QUEUED", "QUEUED",
                Instant.now(), null, List.of(), false);
        when(jobs.start(REQUEST)).thenReturn(snapshot);
        when(jobs.get(id)).thenReturn(Optional.of(snapshot));
        Path report = Files.writeString(temp.resolve("migration-report.html"), "<html>test report</html>");
        when(jobs.report(id)).thenReturn(Optional.of(report));
        var started = mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + grant)
                .contentType("application/json").content(RUN)).andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        var response = new ObjectMapper().readTree(started.getResponse().getContentAsString());
        assertEquals(id.toString(), response.get("job").get("id").asText());
        String readKey = response.get("readToken").asText();
        assertNotEquals(grant, readKey);
        mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + grant)
                .contentType("application/json").content(RUN)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + readKey)
                .contentType("application/json").content(RUN)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/" + id).header("Authorization", "Bearer " + grant)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/" + UUID.randomUUID()).header("Authorization", "Bearer " + readKey)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/" + id + "/report").header("Authorization", "Bearer " + OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/" + id).header("Authorization", "Bearer " + readKey))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/jobs/" + id + "/report").header("Authorization", "Bearer " + readKey))
                .andExpect(status().isOk()).andExpect(content().string("<html>test report</html>"))
                .andExpect(header().string("Cache-Control", "no-store"));
        Path changes=Files.writeString(temp.resolve("changes.txt"),"MODIFIED pom.xml");
        when(jobs.artifact(id,ExternalArtifacts.CHANGES)).thenReturn(Optional.of(changes));
        mvc.perform(get("/api/jobs/"+id+"/artifacts/changes").header("Authorization","Bearer "+OWNER)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/"+UUID.randomUUID()+"/artifacts/changes").header("Authorization","Bearer "+readKey)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jobs/"+id+"/artifacts/changes").header("Authorization","Bearer "+readKey))
                .andExpect(status().isOk()).andExpect(content().string("MODIFIED pom.xml"))
                .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/jobs/"+id+"/artifacts/other").header("Authorization","Bearer "+readKey)).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/disable").header("Authorization", "Bearer " + OWNER)).andExpect(status().isOk());
        mvc.perform(get("/api/jobs/" + id).header("Authorization", "Bearer " + readKey)).andExpect(status().isOk());
        verify(jobs, times(1)).start(REQUEST);
    }
}
