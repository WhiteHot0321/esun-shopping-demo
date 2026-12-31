package com.esun.shop.integration;

import com.esun.shop.llm.ChatMessage;
import com.esun.shop.llm.ChatResult;
import com.esun.shop.llm.LlmClient;
import com.esun.shop.llm.ToolSpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Task 110: the support assistant must see the stock left after an order or a cancellation, although neither of them
 * re-indexes the product. Everything is real (HTTP, order flow, retrieval snapshot, MySQL) except the model, which only
 * records the system prompt it was given and counts every call.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class SupportLiveStockIntegrationTest extends AbstractMySqlIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecordingLlm llm;

    @TestConfiguration
    static class StubLlmConfig {
        @Bean
        @Primary
        RecordingLlm recordingLlm() {
            return new RecordingLlm();
        }
    }

    /** The index keeps saying 5 the whole time; every expected stock below differs from it. */
    @Test
    void stockInThePromptFollowsOrdersAndCancellationForGuestsAndMembers() throws Exception {
        String product = createProduct(5);
        String buyer = buyerWithAddress();
        assertPromptsShowStock(buyer, product, 5);

        int modelCalls = llm.calls;
        String orderId = placeOrder(buyer, product, 2);
        placeOrder(buyer, product, 3);
        assertThat(llm.calls).as("placing an order never calls the model").isEqualTo(modelCalls);
        assertPromptsShowStock(buyer, product, 0);

        modelCalls = llm.calls;
        mvc.perform(authorized(post("/api/orders/{id}/cancel", orderId), buyer)).andExpect(status().isOk());
        assertThat(llm.calls).as("cancelling an order never calls the model").isEqualTo(modelCalls);
        assertPromptsShowStock(buyer, product, 2);
    }

    @Test
    void delistedProductStillInTheIndexIsNotOffered() throws Exception {
        String product = createProduct(5);
        String buyer = buyerWithAddress();
        assertPromptsShowStock(buyer, product, 5);
        // Straight to the database, so the retrieval snapshot still holds the product (as after a failed index removal).
        jdbc.update("UPDATE product SET deleted_at = CURRENT_TIMESTAMP WHERE product_id = ?", product);

        for (String token : new String[]{null, buyer}) {
            JsonNode sources = ask(token, product);
            assertThat(llm.systemPrompt).doesNotContain("Item " + product);
            assertThat(sources.findValuesAsString("sourceId")).doesNotContain(product);
        }
    }

    private void assertPromptsShowStock(String buyer, String product, int stock) throws Exception {
        for (String token : new String[]{null, buyer}) {
            ask(token, product);
            assertThat(llm.systemPrompt).as(token == null ? "guest prompt" : "member prompt")
                    .containsOnlyOnce("Item " + product)
                    .contains("商品名稱：Item " + product + "；價格：NT$600.00；庫存：" + stock + " 件");
        }
    }

    /** Asks about one product and returns the sources; a null token is a guest. */
    private JsonNode ask(String token, String product) throws Exception {
        llm.systemPrompt = null;
        MockHttpServletRequestBuilder request = json(post("/api/support/ask"), Map.of("question", product + " 還有貨嗎？"));
        String body = mvc.perform(token == null ? request : authorized(request, token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(llm.systemPrompt).isNotNull();
        return mapper.readTree(body).path("data").path("sources");
    }

    private String createProduct(int quantity) throws Exception {
        String product = "LIVE-" + tag();
        llm.topic = product;
        String seller = register("SELLER");
        mvc.perform(authorized(json(post("/api/admin/products"), Map.of("productId", product,
                "productName", "Item " + product, "price", 600, "quantity", quantity)), seller)).andExpect(status().isOk());
        return product;
    }

    private String buyerWithAddress() throws Exception {
        String token = register("BUYER");
        mvc.perform(authorized(json(post("/api/member/addresses"), Map.of("label", "住家", "receiverName", "測試收件人",
                "phone", "0912-345-678", "postalCode", "100", "address", "台北市中正區測試路 1 號", "isDefault", true)),
                token)).andExpect(status().isOk());
        return token;
    }

    private String placeOrder(String token, String product, int quantity) throws Exception {
        String body = mvc.perform(authorized(json(post("/api/orders"), Map.of("requestId", UUID.randomUUID().toString(),
                        "payStatus", "PENDING", "items", List.of(Map.of("productId", product, "quantity", quantity)))), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).path("data").path("orderId").asText();
    }

    private String register(String role) throws Exception {
        String email = "live-" + role.toLowerCase() + "-" + tag() + "@example.com";
        Map<String, String> credentials = Map.of("email", email, "password", "password123");
        mvc.perform(json(post("/api/auth/register"), credentials)).andExpect(status().isOk());
        jdbc.update("UPDATE member SET role = ? WHERE email = ?", role, email);
        String body = mvc.perform(json(post("/api/auth/login"), credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).path("data").path("token").asText();
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
    }

    private static MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** Places texts that mention {@link #topic} next to each other, so a question about it always finds the product. */
    static class RecordingLlm implements LlmClient {
        volatile String topic = "";
        volatile String systemPrompt;
        volatile int calls;

        @Override
        public synchronized String chat(String systemPrompt, String userPrompt) {
            calls++;
            this.systemPrompt = systemPrompt;
            return "stub";
        }

        @Override
        public synchronized ChatResult chatWithTools(List<ChatMessage> messages, List<ToolSpec> tools) {
            calls++;
            this.systemPrompt = messages.get(0).content();
            return new ChatResult("stub", List.of());
        }

        @Override
        public synchronized float[] embed(String text) {
            calls++;
            return text.contains(topic) ? new float[]{1f, 0f} : new float[]{0f, 1f};
        }

        /** A model name of its own keeps rows indexed by other test classes out of the vector search. */
        @Override
        public String embedModel() {
            return "stub-embed-live-stock";
        }
    }
}
