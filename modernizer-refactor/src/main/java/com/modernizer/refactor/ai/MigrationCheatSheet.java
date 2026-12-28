package com.modernizer.refactor.ai;

import com.modernizer.core.model.CompilerError;
import com.modernizer.core.model.TestFailure;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Selects compact, relevant Java 21 / Spring Boot 3.4 migration hints so local 7B/3B
 * models stay within tight context budgets without losing critical API patterns.
 */
final class MigrationCheatSheet {

    private static final String JAVAX_HINT =
            "- Namespace: replace javax.persistence.*, javax.validation.*, javax.servlet.*, javax.annotation.* with jakarta.*.";

    private static final String SECURITY_HINT = """
            - Spring Security 6: remove WebSecurityConfigurerAdapter; expose @Bean SecurityFilterChain securityFilterChain(HttpSecurity http)
              using lambda DSL: http.csrf(csrf -> csrf.disable()).authorizeHttpRequests(auth -> auth.requestMatchers(...).permitAll().anyRequest().authenticated())
              .httpBasic(Customizer.withDefaults()) and expose @Bean UserDetailsService (InMemoryUserDetailsManager) + PasswordEncoder.
            - Note: OpenRewrite may leave User.builder().username("...").build() WITHOUT .password(...) or .roles(...),
              causing 'Cannot pass null or empty values to constructor' at startup or HTTP 401 in tests.
              ALWAYS restore the exact original password and roles from the baseline diff (never invent a different password like 'admin123').""";

    private static final String JUNIT_HINT = """
            - JUnit 5: replace org.junit.Test / Assert / @RunWith(SpringRunner.class) with org.junit.jupiter.api.Test,
              org.junit.jupiter.api.Assertions.*, and @ExtendWith(SpringExtension.class) (or @SpringBootTest/@WebMvcTest).""";

    private static final String REMOVED_JDK_HINT =
            "- Removed JDK 8 APIs: replace sun.misc.BASE64Encoder/Decoder with java.util.Base64; replace javax.xml.bind.* with jakarta.xml.bind.*.";

    private MigrationCheatSheet() {
    }

    static String selectHints(
            String fileContent,
            List<CompilerError> compilerErrors,
            List<TestFailure> testFailures
    ) {
        StringBuilder corpus = new StringBuilder(fileContent == null ? "" : fileContent);
        for (CompilerError error : compilerErrors) {
            corpus.append('\n').append(error.message());
        }
        for (TestFailure failure : testFailures) {
            corpus.append('\n').append(failure.message());
        }
        String lower = corpus.toString().toLowerCase(Locale.ROOT);

        List<String> hints = new ArrayList<>();
        hints.add(JAVAX_HINT);

        if (containsAny(lower, "websecurityconfigureradapter", "antmatchers", "authorizerequests",
                "securityfilterchain", "httpsecurity", "inmemoryuserdetailsmanager", "cannot pass null or empty values")) {
            hints.add(SECURITY_HINT);
        }
        if (containsAny(lower, "org.junit.", "@runwith", "springrunner", "junit.framework", "assert.")) {
            hints.add(JUNIT_HINT);
        }
        if (containsAny(lower, "sun.misc.base64", "javax.xml.bind")) {
            hints.add(REMOVED_JDK_HINT);
        }
        return String.join("\n", hints);
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
