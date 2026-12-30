package com.modernizer.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.nio.file.Path;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MigrationControllerTest {
    @TempDir Path temp;
    @Test void authenticationAndRequestValidationAreEnforced() throws Exception {
        MigrationJobs jobs = new MigrationJobs(temp.toString(), temp.resolve("jobs").toString(), 1);
        try {
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new MigrationController(jobs, "test-secret", "https://example.com")).build();
            mvc.perform(post("/api/jobs").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/jobs").header("Authorization", "Bearer test-secret")
                    .contentType("application/json").content("{\"repository\":\"../bad\",\"mode\":\"hybrid\",\"maxRetries\":3}"))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/jobs/"+UUID.randomUUID())).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/jobs/"+UUID.randomUUID()).header("Authorization", "Bearer test-secret")).andExpect(status().isNotFound());
        } finally { jobs.stop(); }
    }
}
