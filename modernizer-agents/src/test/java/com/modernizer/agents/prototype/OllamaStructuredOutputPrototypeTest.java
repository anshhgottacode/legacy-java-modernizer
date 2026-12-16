package com.modernizer.agents.prototype;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(classes = OllamaStructuredOutputPrototypeTest.TestConfig.class)
class OllamaStructuredOutputPrototypeTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestConfig {
    }

    public record JavaFixResult(String summary, String fixedCode) {
    }

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    @Test
    void fixesJavaxImportsIntoStructuredRecord() {
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live Ollama prototype test: Ollama not reachable at 127.0.0.1:11434"
        );

        String brokenJava = """
                package com.legacy.employee.model;

                import javax.persistence.Entity;
                import javax.persistence.GeneratedValue;
                import javax.persistence.Id;
                import javax.validation.constraints.NotBlank;

                @Entity
                public class Employee {
                    @Id
                    @GeneratedValue
                    private Long id;

                    @NotBlank
                    private String name;
                }
                """;

        JavaFixResult result = requestFix(
                """
                        You are a Java 21 and Spring Boot 3 migration assistant.
                        Migrate the provided Java snippet from javax.* to jakarta.* without removing fields or annotations.
                        """,
                """
                        Fix this Spring Boot 2 class for Spring Boot 3 / Jakarta EE 10:

                        ```java
                        %s
                        ```
                        """.formatted(brokenJava)
        );

        System.out.println("Ollama summary: " + result.summary());
        System.out.println("Ollama fixedCode:\n" + result.fixedCode());

        assertTrue(result.fixedCode().contains("jakarta.persistence.Entity"));
        assertTrue(result.fixedCode().contains("jakarta.validation.constraints.NotBlank"));
        assertFalse(result.fixedCode().contains("javax.persistence"));
        assertFalse(result.fixedCode().contains("javax.validation"));
    }

    @Test
    void migratesSecurityConfigWithoutWebSecurityConfigurerAdapter() {
        String legacySecurityConfig = """
                package com.legacy.employee.config;

                import org.springframework.context.annotation.Bean;
                import org.springframework.context.annotation.Configuration;
                import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
                import org.springframework.security.config.annotation.web.builders.HttpSecurity;
                import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
                import org.springframework.security.config.annotation.web.configuration.WebSecurityConfigurerAdapter;
                import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
                import org.springframework.security.crypto.password.PasswordEncoder;

                @Configuration
                @EnableWebSecurity
                public class SecurityConfig extends WebSecurityConfigurerAdapter {

                    @Bean
                    public PasswordEncoder passwordEncoder() {
                        return new BCryptPasswordEncoder();
                    }

                    @Override
                    protected void configure(AuthenticationManagerBuilder auth) throws Exception {
                        auth.inMemoryAuthentication()
                                .withUser("admin")
                                .password(passwordEncoder().encode("password"))
                                .roles("ADMIN");
                    }

                    @Override
                    protected void configure(HttpSecurity http) throws Exception {
                        http
                                .csrf().disable()
                                .authorizeRequests()
                                    .antMatchers("/actuator/health").permitAll()
                                    .antMatchers("/api/employees/**").authenticated()
                                    .anyRequest().authenticated()
                                .and()
                                .httpBasic();
                    }
                }
                """;

        JavaFixResult result = requestFix(
                """
                        You are a Java 21 and Spring Boot 3.4 / Spring Security 6 migration assistant.
                        Remove WebSecurityConfigurerAdapter, expose @Bean SecurityFilterChain and @Bean UserDetailsService,
                        and use authorizeHttpRequests, requestMatchers, and Lambda DSL (no antMatchers or .and()).
                        """,
                """
                        Migrate this Spring Security 5 configuration to Spring Security 6:

                        ```java
                        %s
                        ```
                        """.formatted(legacySecurityConfig)
        );

        System.out.println("Ollama SecurityConfig summary: " + result.summary());
        System.out.println("Ollama SecurityConfig fixedCode:\n" + result.fixedCode());

        assertTrue(result.fixedCode().contains("SecurityFilterChain"));
        assertTrue(result.fixedCode().contains("UserDetailsService"));
        assertTrue(result.fixedCode().contains("authorizeHttpRequests"));
        assertTrue(result.fixedCode().contains("requestMatchers"));
        assertFalse(result.fixedCode().contains("WebSecurityConfigurerAdapter"));
        assertFalse(result.fixedCode().contains("antMatchers"));
    }

    private JavaFixResult requestFix(String systemPrompt, String userPrompt) {
        Assumptions.assumeTrue(
                isOllamaReachable(),
                "Skipping live Ollama prototype test: Ollama not reachable at 127.0.0.1:11434"
        );

        ChatClient chatClient = chatClientBuilder.build();
        JavaFixResult result = chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .call()
                .entity(JavaFixResult.class);

        assertNotNull(result);
        assertNotNull(result.summary());
        assertFalse(result.summary().isBlank());
        assertNotNull(result.fixedCode());
        return result;
    }

    private static boolean isOllamaReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 11434), 500);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
