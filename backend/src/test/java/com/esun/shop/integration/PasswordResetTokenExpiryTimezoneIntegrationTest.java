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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Task 092. Password-reset tokens are the one place that deliberately uses UTC: the application writes
 * {@code LocalDateTime.now(UTC) + 30 min} and SQL compares with {@code UTC_TIMESTAMP()}. With the database, JVM and JDBC
 * all on Asia/Taipei that must stay a 30 minute window. This exercises the real issue path ({@code /forgot-password})
 * rather than inserting a fixture, then checks the boundaries: a freshly issued token works, one that expired 1 minute
 * ago is rejected, one that expires in 5 minutes works. The raw token never leaves the application (it is not logged,
 * which is asserted here too), so the test replaces only the stored hash and keeps the row and expiry the application wrote.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class PasswordResetTokenExpiryTimezoneIntegrationTest extends AbstractMySqlIntegrationTest {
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

        // 4. Submitting a token, accepted or rejected, must not write it to the log either.
        assertThat(output.getAll()).as("submitted reset tokens in the log").doesNotContain(fresh, expired, nearExpiry);
    }

    private String issueToken(CapturedOutput output) throws Exception {
        int logged = output.getAll().length();
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk());
        assertThat(output.getAll().substring(logged)).as("no reset token (64 hex characters) in the log")
                .doesNotContainPattern("[0-9a-fA-F]{64}");

        String knownToken = "known-token-" + UUID.randomUUID();
        String knownHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(knownToken.getBytes(StandardCharsets.UTF_8)));
        int replaced = jdbc.update("UPDATE password_reset_token SET token_hash = ? "
                + "WHERE used_at IS NULL AND member_id = (SELECT id FROM member WHERE email = ?)", knownHash, email);
        assertThat(replaced).as("exactly one unused token was issued").isEqualTo(1);
        return knownToken;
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
