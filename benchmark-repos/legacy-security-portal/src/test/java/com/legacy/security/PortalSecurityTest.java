package com.legacy.security;

import com.legacy.security.filter.RequestAuditFilter;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
public class PortalSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void publicPingAllowsAnonymousAccessAndSetsAuditHeader() throws Exception {
        mockMvc.perform(get("/api/public/ping"))
                .andExpect(status().isOk())
                .andExpect(header().string(RequestAuditFilter.AUDIT_HEADER, RequestAuditFilter.AUDIT_VALUE))
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    public void docsEndpointRejectsUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/docs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void docsEndpointAllowsReaderBasicAuth() throws Exception {
        mockMvc.perform(get("/api/docs").with(httpBasic("reader", "reader-pass")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("architecture.pdf")));
    }

    @Test
    @WithMockUser(roles = "USER")
    public void adminAuditRejectsUserRole() throws Exception {
        mockMvc.perform(get("/api/admin/audit"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    public void adminAuditAllowsAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.audit").value("enabled"));
    }

    @Test
    @WithMockUser(roles = "USER")
    public void exportRejectsNonAdminViaMethodSecurity() throws Exception {
        mockMvc.perform(post("/api/docs/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"runbook.md\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    public void exportAllowsAdminViaMethodSecurity() throws Exception {
        mockMvc.perform(post("/api/docs/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"runbook.md\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("exported:runbook.md"));
    }
}
