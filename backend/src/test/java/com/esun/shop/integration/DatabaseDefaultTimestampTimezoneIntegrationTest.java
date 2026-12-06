package com.esun.shop.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Task 092. Timestamps that come from a column default ({@code DEFAULT CURRENT_TIMESTAMP}) are decided by the MySQL
 * server clock, not by the application. The project convention is that the database, the JVM and the JDBC URL are all
 * Asia/Taipei and that the stored value is the Taipei wall clock. {@link TimestampSerializationIntegrationTest} cannot
 * see a violation because it inserts fixed literals; this test places a real order and brackets the moment of
 * placement with the Taipei wall clock, at three layers: the raw stored value, the order API and the status timeline.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class DatabaseDefaultTimestampTimezoneIntegrationTest extends AbstractMySqlIntegrationTest {
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    /** DATETIME(0) rounds the fraction, and the clocks of the test JVM and the container are not identical. */
    private static final Duration TOLERANCE = Duration.ofSeconds(5);

    private final String tag = UUID.randomUUID().toString().substring(0, 12);
    private final String productId = "TZ-" + tag;
    private final String buyerEmail = "tz-buyer-" + tag + "@example.com";
    private String orderId;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @AfterEach
    void cleanUpFixtures() {
        if (orderId != null) {
            jdbc.update("DELETE FROM order_status_history WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM order_detail WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM order_request WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM shop_order WHERE order_id = ?", orderId);
        }
        jdbc.update("DELETE FROM shopping_cart WHERE member_id = (SELECT id FROM member WHERE email = ?)", buyerEmail);
        jdbc.update("DELETE FROM shipping_address WHERE member_id = (SELECT id FROM member WHERE email = ?)", buyerEmail);
        jdbc.update("DELETE FROM product WHERE product_id = ?", productId);
        jdbc.update("DELETE FROM member WHERE email = ?", buyerEmail);
    }

    @Test
    void orderCreatedAtStoredAndServedAsTaipeiWallClock() throws Exception {
        jdbc.update("INSERT INTO product (product_id, product_name, price, quantity) VALUES (?, ?, 100.00, 5)",
                productId, "Timezone probe " + tag);
        String token = register(buyerEmail);
        mvc.perform(post("/api/member/addresses").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("label", "home", "receiverName", "Probe",
                                "phone", "0912-345-678", "postalCode", "100", "address", "Taipei test road 1",
                                "isDefault", true))))
                .andExpect(status().isOk());

        LocalDateTime before = LocalDateTime.now(TAIPEI);
        String response = mvc.perform(post("/api/orders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("requestId", UUID.randomUUID().toString(),
                                "payStatus", "PENDING",
                                "items", List.of(Map.of("productId", productId, "quantity", 1))))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        LocalDateTime after = LocalDateTime.now(TAIPEI);
        orderId = JsonPath.read(response, "$.data.orderId");
        LocalDateTime earliest = before.minus(TOLERANCE);
        LocalDateTime latest = after.plus(TOLERANCE);

        // Layer 1: the literal the server stored. CAST AS CHAR bypasses every driver time conversion.
        LocalDateTime storedOrder = LocalDateTime.parse(jdbc.queryForObject(
                "SELECT CAST(created_at AS CHAR) FROM shop_order WHERE order_id = ?", String.class, orderId)
                .replace(' ', 'T'));
        LocalDateTime storedHistory = LocalDateTime.parse(jdbc.queryForObject(
                "SELECT CAST(created_at AS CHAR) FROM order_status_history WHERE order_id = ?", String.class, orderId)
                .replace(' ', 'T'));
        assertThat(storedOrder).as("shop_order.created_at as stored").isBetween(earliest, latest);
        assertThat(storedHistory).as("order_status_history.created_at as stored").isBetween(earliest, latest);

        // Layer 2 and 3: what the API serves to the buyer (detail and list) and in the status timeline.
        String detail = mvc.perform(get("/api/orders/{id}", orderId).header("Authorization", "Bearer " + token)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(apiTime(detail, "$.data.createdAt")).as("detail createdAt").isBetween(earliest, latest);
        assertThat(apiTime(detail, "$.data.timeline[0].createdAt")).as("timeline createdAt")
                .isBetween(earliest, latest);

        String list = mvc.perform(get("/api/orders").header("Authorization", "Bearer " + token)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> listed = JsonPath.read(list, "$.data.orders[?(@.orderId=='" + orderId + "')].createdAt");
        assertThat(listed).hasSize(1);
        assertThat(LocalDateTime.parse(listed.get(0))).as("list createdAt").isBetween(earliest, latest);
    }

    private static LocalDateTime apiTime(String json, String path) {
        return LocalDateTime.parse(JsonPath.<String>read(json, path));
    }

    private String register(String email) throws Exception {
        String credentials = mapper.writeValueAsString(Map.of("email", email, "password", "password123"));
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.token");
    }
}
