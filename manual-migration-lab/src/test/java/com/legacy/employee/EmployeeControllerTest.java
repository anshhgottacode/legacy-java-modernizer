package com.legacy.employee;

import com.legacy.employee.model.Employee;
import com.legacy.employee.repository.EmployeeRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
public class EmployeeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employeeRepository;

    private String basicAuthHeader;

    @BeforeEach
    public void setUp() {
        employeeRepository.deleteAll();
        employeeRepository.save(new Employee("Alice", "alice@example.com", "Engineering"));
        String credentials = "admin:password";
        basicAuthHeader = "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void listEmployeesRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/employees"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void listEmployeesReturnsSeededEmployeeWhenAuthenticated() throws Exception {
        mockMvc.perform(get("/api/employees")
                        .header("Authorization", basicAuthHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Alice"));

        Assertions.assertEquals(1, employeeRepository.count());
    }

    @Test
    public void createEmployeePersistsValidPayload() throws Exception {
        String payload = "{\"name\":\"Bob\",\"email\":\"bob@example.com\",\"department\":\"Platform\"}";

        mockMvc.perform(post("/api/employees")
                        .header("Authorization", basicAuthHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber());

        Assertions.assertEquals(2, employeeRepository.count());
    }

    @Test
    public void createEmployeeRejectsBlankEmail() throws Exception {
        String payload = "{\"name\":\"Invalid\",\"email\":\"\",\"department\":\"Platform\"}";

        mockMvc.perform(post("/api/employees")
                        .header("Authorization", basicAuthHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void deleteEmployeeRemovesRecordAndReturnsNoContent() throws Exception {
        Employee alice = employeeRepository.findAll().get(0);
        Long aliceId = alice.getId();

        mockMvc.perform(delete("/api/employees/{id}", aliceId)
                        .header("Authorization", basicAuthHeader))
                .andExpect(status().isNoContent());

        Assertions.assertEquals(0, employeeRepository.count());
    }
}
