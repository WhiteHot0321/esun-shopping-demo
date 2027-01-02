package com.esun.shop.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class TimestampSerializationIntegrationTest extends AbstractMySqlIntegrationTest {
    private final String tag = UUID.randomUUID().toString().substring(0, 24);
    private final String orderId = "TS-" + tag;
    private final String buyerEmail = "timestamp-buyer-" + tag + "@example.com";
    private final String adminEmail = "timestamp-admin-" + tag + "@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanUpFixtures() {
        // audit_log is append-only (V6); its rows use a random target id, so they can stay.
        jdbc.update("DELETE FROM order_status_history WHERE order_id = ?", orderId);
        jdbc.update("DELETE FROM shop_order WHERE order_id = ?", orderId);
        jdbc.update("DELETE FROM member WHERE email IN (?, ?)", buyerEmail, adminEmail);
    }

    @Test
    void orderAndAuditTimestampsPreserveTheirJsonRepresentation() throws Exception {
        String buyerToken = tokenWithRole(buyerEmail, "BUYER");
        String adminToken = tokenWithRole(adminEmail, "ADMIN");

        jdbc.update("""
                INSERT INTO shop_order (order_id, member_id, price, order_status, created_at)
                VALUES (?, ?, 100.00, 'CONFIRMED', '2026-03-04 23:59:58')
                """, orderId, buyerEmail);
        jdbc.update("""
                INSERT INTO order_status_history (order_id, from_status, to_status, actor, actor_role, created_at)
                VALUES (?, NULL, 'CREATED', ?, 'BUYER', '2026-03-04 23:59:58.120'),
                       (?, 'CREATED', 'CONFIRMED', ?, 'ADMIN', '2026-03-04 23:59:59.999')
                """, orderId, buyerEmail, orderId, adminEmail);
        jdbc.update("""
                INSERT INTO audit_log (actor, actor_role, action, target_type, target_id, created_at)
                VALUES (?, 'ADMIN', 'ORDER_STATUS_CHANGE', 'ORDER', ?, '2026-03-04 23:59:59.123')
                """, adminEmail, orderId);

        mvc.perform(get("/api/orders/{orderId}", orderId)
                        .header("Authorization", "Bearer " + buyerToken).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdAt").value("2026-03-04T23:59:58"))
                .andExpect(jsonPath("$.data.timeline.length()").value(2))
                .andExpect(jsonPath("$.data.timeline[0].createdAt").value("2026-03-04T23:59:58.12"))
                .andExpect(jsonPath("$.data.timeline[1].createdAt").value("2026-03-04T23:59:59.999"));

        mvc.perform(get("/api/admin/audit-logs").param("targetId", orderId)
                        .header("Authorization", "Bearer " + adminToken).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.entries[0].createdAt").value("2026-03-04T23:59:59.123"));
    }

    private String tokenWithRole(String email, String role) throws Exception {
        String credentials = """
                {"email":"%s","password":"password123"}
                """.formatted(email);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isOk());
        jdbc.update("UPDATE member SET role = ? WHERE email = ?", role, email);
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.token");
    }
}
