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
        mvc.perform(post("/api/admin/disable").header("Authorization", "Bearer " + OWNER)).andExpect(status().isOk());
        mvc.perform(get("/api/jobs/" + id).header("Authorization", "Bearer " + readKey)).andExpect(status().isOk());
        verify(jobs, times(1)).start(REQUEST);
    }
}
