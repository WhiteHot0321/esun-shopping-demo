package com.esun.shop.integration;

import com.esun.shop.dto.OrderItemRequest;
import com.esun.shop.llm.ChatMessage;
import com.esun.shop.llm.ChatResult;
import com.esun.shop.llm.LlmClient;
import com.esun.shop.llm.ToolSpec;
import com.esun.shop.service.StockCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 103: Tomcat accepts requests before the ApplicationRunners finish, and the first embedding index can take many
 * seconds. This starts the real application on an empty Redis and observes that window from inside: the first
 * {@code embed} call of the indexer runs while the index is still being built.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {"stock.redis.enabled=true", "stock.redis.audit-interval-ms=3600000",
        "llm.indexing.enabled=true"})
@DirtiesContext
class StartupTrafficIntegrationTest extends AbstractMySqlIntegrationTest {
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);
    static { REDIS.start(); }

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @TestConfiguration
    static class ProbeConfig {
        @Bean
        @Primary
        StartupProbe startupProbe(StringRedisTemplate redis, ObjectProvider<StockCacheService> stock) {
            return new StartupProbe(redis, stock);
        }
    }

    @Autowired StartupProbe probe;
    @Autowired StockCacheService stockCache;

    @Test
    void stockCountersExistBeforeTheWebServerAcceptsRequests() {
        assertThat(probe.stockAtWebServerStart).isNotNull();
    }

    @Test
    void orderDuringIndexingReservesInRedisWithoutLatchingDbOnlyMode() {
        assertThat(probe.reservationDuringIndexing).isEqualTo(StockCacheService.Reservation.RESERVED);
        assertThat(stockCache.dependencySnapshot().mode()).isEqualTo(StockCacheService.DependencyMode.ENABLED);
    }

    @Test
    void supportAnswers503WhileTheIndexIsBeingBuiltAnd200Afterwards() throws Exception {
        assertThat(probe.supportStatusDuringIndexing).isEqualTo(503);
        assertThat(probe.supportBodyDuringIndexing).contains("AI 客服服務暫時無法使用");

        assertThat(probe.askSupport().statusCode()).isEqualTo(200);
    }

    /** Stands in for the model and records what a client would see during startup. */
    static class StartupProbe implements LlmClient {
        private final StringRedisTemplate redis;
        private final ObjectProvider<StockCacheService> stock;
        private int port;
        volatile String stockAtWebServerStart;
        volatile StockCacheService.Reservation reservationDuringIndexing;
        volatile int supportStatusDuringIndexing;
        volatile String supportBodyDuringIndexing;

        StartupProbe(StringRedisTemplate redis, ObjectProvider<StockCacheService> stock) {
            this.redis = redis;
            this.stock = stock;
        }

        @EventListener
        void onWebServerStarted(WebServerInitializedEvent event) {
            port = event.getWebServer().getPort();
            stockAtWebServerStart = redis.opsForValue().get("stock:P001");
        }

        HttpResponse<String> askSupport() throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/support/ask"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"question\":\"退款需要多久？\"}")).build();
            return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        @Override
        public float[] embed(String text) {
            if (supportStatusDuringIndexing == 0) {
                supportStatusDuringIndexing = -1; // the request below must not recurse if the guard is missing
                try {
                    OrderItemRequest item = new OrderItemRequest();
                    item.setProductId("P001");
                    item.setQuantity(1);
                    reservationDuringIndexing = stock.getObject().tryDecrease(List.of(item));
                    stock.getObject().compensate(List.of(item));
                    HttpResponse<String> response = askSupport();
                    supportBodyDuringIndexing = response.body();
                    supportStatusDuringIndexing = response.statusCode();
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }
            return new float[]{1f, 0f, 0f};
        }

        @Override
        public String embedModel() {
            return "startup-probe";
        }

        @Override
        public String chat(String systemPrompt, String userPrompt) {
            return "stub";
        }

        @Override
        public ChatResult chatWithTools(List<ChatMessage> messages, List<ToolSpec> tools) {
            throw new UnsupportedOperationException("anonymous questions only");
        }
    }
}
