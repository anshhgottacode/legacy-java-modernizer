# Week 1 Manual Migration — Breaking Error Log

Target: `Java 8 + Spring Boot 2.7.18` -> `Java 21 + Spring Boot 3.4.1`

## Day 2: POM & Jakarta EE (`javax.*` -> `jakarta.*`)

| # | Area | Error / Break Observed | Root Cause | Fix Applied | Automatable By |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `pom.xml` | Target bytecode & Boot BOM mismatch (`1.8` / `2.7.18`) | Spring Boot 3.x requires minimum Java 17 (target: 21) and Jakarta EE 10 dependencies | Updated `spring-boot-starter-parent` to `3.4.1` and `<java.version>21</java.version>` | OpenRewrite (`UpgradeToJava21`, `UpgradeSpringBoot_3_4`) |
| 2 | `Employee.java` | `package javax.persistence does not exist` | Jakarta EE 9+ renamed `javax.persistence.*` to `jakarta.persistence.*` | Replaced `javax.persistence.*` imports with `jakarta.persistence.*` | OpenRewrite (`MigrateJavaxToJakarta`) + `CodeScanner` (`JAVAX_NAMESPACE`) |
| 3 | `Employee.java`, `EmployeeController.java` | `package javax.validation... does not exist` | Bean Validation moved from `javax.validation` to `jakarta.validation` | Replaced `javax.validation.*` imports with `jakarta.validation.*` | OpenRewrite + `CodeScanner` (`JAVAX_NAMESPACE`) |
| 4 | `EmployeeController.java` | `package javax.servlet.http does not exist` | Servlet API moved from `javax.servlet` to `jakarta.servlet` | Replaced `javax.servlet.http.HttpServletRequest` with `jakarta.servlet.http.HttpServletRequest` | OpenRewrite + `CodeScanner` (`JAVAX_NAMESPACE`) |

## Day 3: Spring Security 6 & JUnit 5 Migration

| # | Area | Exact Error / Warning Observed | Root Cause | Fix Applied | Automatable By |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 5 | `SecurityConfig.java` | `cannot find symbol: class WebSecurityConfigurerAdapter` (`[8,72]`, `[14,37]`) and `method does not override` (`[21,5]`, `[29,5]`) | `WebSecurityConfigurerAdapter` was removed in Spring Security 6.0 (Spring Boot 3.0) | Replaced subclassing with `@Bean SecurityFilterChain` and `@Bean UserDetailsService` (`InMemoryUserDetailsManager`) | `CodeScanner` (`SPRING_SECURITY_5`) + OpenRewrite / `AiRefactorAgent` |
| 6 | `SecurityConfig.java` | `cannot find symbol: method antMatchers(java.lang.String)` (`[34,21]`) | `authorizeRequests()` / `antMatchers()` were removed/replaced in favor of `authorizeHttpRequests()` / `requestMatchers()` | Switched to `.authorizeHttpRequests(auth -> auth.requestMatchers(...))` | OpenRewrite (`UpgradeSpringBoot_3_x`) / `AiRefactorAgent` |
| 7 | `SecurityConfig.java` | Warnings: `csrf()` and `authorizeRequests()` deprecated and marked for removal (`[32,17]`, `[33,17]`) | Spring Security 6.1+ standardized on Lambda DSL; chaining `.and()` and no-arg `csrf()`/`httpBasic()` are removed in Security 7 | Replaced `.csrf().disable()` with `.csrf(AbstractHttpConfigurer::disable)` and `.httpBasic()` with `.httpBasic(Customizer.withDefaults())` | `AiRefactorAgent` / OpenRewrite Lambda DSL recipes |
| 8 | `EmployeeControllerTest.java` & `pom.xml` | Legacy JUnit 4 APIs (`@RunWith(SpringRunner.class)`, `org.junit.Test`, `@Before`, `org.junit.Assert`) + `junit-vintage-engine` | Spring Boot 3 standardizes on JUnit 5 Jupiter (`org.junit.jupiter.api.*`); `@SpringBootTest` already includes `SpringExtension` | Migrated to JUnit 5 `@Test`, `@BeforeEach`, `Assertions.assertEquals`, removed `@RunWith` and `junit-vintage-engine` | OpenRewrite (`JUnit4to5Migration`) + `AstIntegrityChecker` verifies test count stays `5` |
