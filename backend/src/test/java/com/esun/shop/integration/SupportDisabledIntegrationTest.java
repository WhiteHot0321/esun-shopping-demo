package com.esun.shop.integration;

import com.esun.shop.dto.CreateProductRequest;
import com.esun.shop.service.ProductService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 123: {@code llm.provider=none} in the prod profile. The application starts with indexing left on (as the
 * production compose file does), offers no assistant, never answers 5xx for it, exports no Ollama series (so the
 * OllamaUnavailable alert has nothing to fire on), and product writes do not touch the embedding table.
 */
@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMetrics
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "MANAGEMENT_PORT=0",
        "spring.data.redis.host=localhost",
        "jwt.secret=support-disabled-test-secret-0123456789abcdef",
        "cors.allowed-origins=https://shop.example.com",
        "payment.provider=none",
        "payment.callback-secret=support-disabled-callback-secret-0123",
        "llm.provider=none",
        "llm.indexing.enabled=true"
})
class SupportDisabledIntegrationTest extends AbstractMySqlIntegrationTest {
    private static final String SELLER = "support-off-seller@example.com";
    private static final String PRODUCT_ID = "SUPOFF1";

    @LocalServerPort int serverPort;
    @LocalManagementPort int managementPort;
    @Autowired TestRestTemplate rest;
    @Autowired ProductService products;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void removeProduct() {
        jdbc.update("DELETE FROM doc_embedding WHERE source_id = ?", PRODUCT_ID);
        jdbc.update("DELETE FROM product WHERE product_id = ?", PRODUCT_ID);
    }

    @Test
    void statusSaysDisabledAndAskingIs404InsteadOfA5xx() {
        ResponseEntity<String> status = rest.getForEntity(
                "http://localhost:" + serverPort + "/api/support/status", String.class);
        assertThat(status.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(status.getBody()).contains("\"enabled\":false");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> ask = rest.postForEntity("http://localhost:" + serverPort + "/api/support/ask",
                new HttpEntity<>("{\"question\":\"怎麼退貨？\"}", headers), String.class);
        assertThat(ask.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(ask.getBody()).contains("未提供 AI 客服");
    }

    @Test
    void readinessIsUpAndNoOllamaSeriesIsExported() {
        ResponseEntity<String> readiness = rest.getForEntity(
                "http://localhost:" + managementPort + "/actuator/health/readiness", String.class);
        assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> metrics = rest.getForEntity(
                "http://localhost:" + managementPort + "/actuator/prometheus", String.class);
        assertThat(metrics.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(metrics.getBody()).contains("shop_orders_success").doesNotContain("shop_llm_ollama_up");
    }

    @Test
    void productCanBeListedAndUnlistedWithoutAModel() {
        jdbc.update("INSERT IGNORE INTO member (email, password_hash, role) VALUES (?, 'x', 'SELLER')", SELLER);
        CreateProductRequest request = new CreateProductRequest();
        request.setProductId(PRODUCT_ID);
        request.setProductName("客服關閉測試商品");
        request.setPrice(new BigDecimal("100"));
        request.setQuantity(3);

        products.createProduct(request, SELLER);

        assertThat(count("SELECT COUNT(*) FROM product WHERE product_id = ? AND deleted_at IS NULL")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM doc_embedding WHERE source_id = ?")).isZero();

        // A vector left from when the assistant was on must still go away with its product.
        jdbc.update("INSERT INTO doc_embedding (source_type, source_id, content, embedding) VALUES ('product', ?, 'x', '[0.1]')",
                PRODUCT_ID);
        products.deleteOwnedProduct(PRODUCT_ID, SELLER);

        assertThat(count("SELECT COUNT(*) FROM doc_embedding WHERE source_id = ?")).isZero();
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class, PRODUCT_ID);
    }
}
