package com.esun.shop.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Task 092. Password-reset tokens are the one place that deliberately uses UTC: the application writes
 * {@code LocalDateTime.now(UTC) + 30 min} and SQL compares with {@code UTC_TIMESTAMP()}. With the database, JVM and JDBC
 * all on Asia/Taipei that must stay a 30 minute window. This exercises the real issue path ({@code /forgot-password},
 * the token is read from the log line because there is no mail service; matched as 64 hex characters because the
 * console encoding of the test JVM can mangle the surrounding text) rather than inserting a fixture, then checks the
 * boundaries: a freshly issued token works, one that expired 1 minute ago is rejected, one that expires in 5 minutes works.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class PasswordResetTokenExpiryTimezoneIntegrationTest extends AbstractMySqlIntegrationTest {
    // 64 hex characters: the console encoding of the test JVM can mangle the Chinese text around the token.
    private static final Pattern LOGGED_TOKEN = Pattern.compile("\\b([0-9a-f]{64})\\b");

    private final String email = "reset-tz-" + UUID.randomUUID() + "@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @AfterEach
    void cleanUpFixtures() {
        jdbc.update("DELETE FROM password_reset_token WHERE member_id = (SELECT id FROM member WHERE email = ?)", email);
        jdbc.update("DELETE FROM member WHERE email = ?", email);
    }

    @Test
    void issuedTokenKeepsAThirtyMinuteWindowAndExpiryBoundariesHold(CapturedOutput output) throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", "original-pw"))))
                .andExpect(status().isOk());

        // 1. Real issue path: expiry is about 30 minutes after "now" on the UTC clock the SQL compares against.
        String fresh = issueToken(output);
        Integer secondsLeft = jdbc.queryForObject(
                "SELECT TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), expires_at) FROM password_reset_token "
                        + "WHERE member_id = (SELECT id FROM member WHERE email = ?) AND used_at IS NULL",
                Integer.class, email);
        assertThat(secondsLeft).as("seconds until expiry on the UTC clock").isBetween(29 * 60, 30 * 60 + 5);
        reset(fresh, "replacement-1").andExpect(status().isOk());

        // 2. Expired 1 minute ago -> rejected, password untouched.
        String expired = issueToken(output);
        setExpiry("UTC_TIMESTAMP() - INTERVAL 1 MINUTE");
        reset(expired, "must-not-apply").andExpect(status().isBadRequest());

        // 3. Expires in 5 minutes -> accepted.
        String nearExpiry = issueToken(output);
        setExpiry("UTC_TIMESTAMP() + INTERVAL 5 MINUTE");
        reset(nearExpiry, "replacement-2").andExpect(status().isOk());
    }

    private String issueToken(CapturedOutput output) throws Exception {
        int logged = output.getAll().length();
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk());
        Matcher token = LOGGED_TOKEN.matcher(output.getAll().substring(logged));
        assertThat(token.find()).as("reset token written to the log").isTrue();
        return token.group(1);
    }

    private void setExpiry(String sqlExpression) {
        // Only the not-yet-used token of this member exists (issuing a new one retires the earlier ones).
        jdbc.update("UPDATE password_reset_token SET expires_at = " + sqlExpression
                + " WHERE used_at IS NULL AND member_id = (SELECT id FROM member WHERE email = ?)", email);
    }

    private org.springframework.test.web.servlet.ResultActions reset(String token, String newPassword) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("token", token, "newPassword", newPassword))));
    }
}
