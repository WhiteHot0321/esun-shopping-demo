package com.esun.shop.security;

import com.esun.shop.controller.OrderController;
import com.esun.shop.controller.ProductController;
import com.esun.shop.controller.SupportController;
import com.esun.shop.dto.SupportAnswer;
import com.esun.shop.model.Member;
import com.esun.shop.model.Product;
import com.esun.shop.service.OrderService;
import com.esun.shop.service.ProductService;
import com.esun.shop.service.SupportService;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end exercise of {@link JwtAuthFilter} sitting in front of the real controllers,
 * via MockMvc - not a mocked-out unit test of the filter in isolation. The real
 * {@link JwtService} is brought in with {@code @Import} (it's a plain {@code @Component},
 * so {@code @WebMvcTest} doesn't scan it by default) and a fixed test secret, so tokens
 * used here are validated by the exact same signature/expiry logic production uses; only
 * OrderService/ProductService are mocked, same as the rest of this codebase's MockMvc tests.
 *
 * Confirms the endpoint-protection decision: POST /api/orders and POST /api/products
 * require a valid Bearer token (401 without one, 200 with one, same response shape as
 * before), while GET /api/products/available stays public for browsing.
 */
@WebMvcTest(controllers = {OrderController.class, ProductController.class, SupportController.class})
@Import({com.esun.shop.security.ActiveMemberTestConfig.class, JwtAuthFilter.class, JwtService.class})
@TestPropertySource(properties = {
        "jwt.secret=integration-test-secret-key-at-least-32-bytes-long",
        "jwt.expiration-ms=3600000"
})
class JwtAuthFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private com.esun.shop.service.OrderStatusService orderStatusService;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private SupportService supportService;

    private String validAuthHeader() {
        return "Bearer " + jwtService.generateToken("user@example.com");
    }

    private String sellerAuthHeader() {
        return "Bearer " + jwtService.generateToken("seller@example.com", Member.Role.SELLER);
    }

    @Test
    void createOrder_withoutToken_returns401AndNeverCallsService() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "requestId", "00000000-0000-4000-8000-000000000001",
                "memberId", "M001",
                "payStatus", "PENDING",
                "items", List.of(Map.of("productId", "P001", "quantity", 1))));

        mockMvc.perform(post("/api/orders").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        verify(orderService, never()).createOrder(any());
    }

    @Test
    void createOrder_withInvalidToken_returns401() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "requestId", "00000000-0000-4000-8000-000000000002",
                "memberId", "M001",
                "payStatus", "PENDING",
                "items", List.of(Map.of("productId", "P001", "quantity", 1))));

        mockMvc.perform(post("/api/orders")
                        .header(AUTHORIZATION, "Bearer not-a-real-jwt")
                        .contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());

        verify(orderService, never()).createOrder(any());
    }

    @Test
    void createOrder_withValidToken_succeedsWithSameResponseShapeAsBefore() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "requestId", "00000000-0000-4000-8000-000000000003",
                "memberId", "M001",
                "payStatus", "PENDING",
                "items", List.of(Map.of("productId", "P001", "quantity", 1))));

        when(orderService.createOrder(any())).thenReturn("ORD123");

        mockMvc.perform(post("/api/orders")
                        .header(AUTHORIZATION, validAuthHeader())
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.orderId").value("ORD123"));
    }

    @Test
    void createProduct_withoutToken_returns401AndNeverCallsService() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "productId", "P100",
                "productName", "new product",
                "price", "9.99",
                "quantity", 5));

        mockMvc.perform(post("/api/products").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());

        verify(productService, never()).createProduct(any());
    }

    @Test
    void createProduct_withBuyerToken_returns403() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "productId", "P100",
                "productName", "new product",
                "price", "9.99",
                "quantity", 5));

        mockMvc.perform(post("/api/products")
                        .header(AUTHORIZATION, validAuthHeader())
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden());

        verify(productService, never()).createProduct(any(), any());
    }

    @Test
    void createProduct_withSellerToken_succeeds() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "productId", "P100",
                "productName", "new product",
                "price", "9.99",
                "quantity", 5));

        mockMvc.perform(post("/api/products")
                        .header(AUTHORIZATION, sellerAuthHeader())
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(productService).createProduct(any(), eq("seller@example.com"));
    }

    @Test
    void getAvailableProducts_withoutToken_staysPublicAndReturns200() throws Exception {
        Product p = new Product();
        p.setProductId("P001");
        p.setProductName("existing product");
        p.setPrice(new BigDecimal("10.00"));
        p.setQuantity(3);
        when(productService.getAvailableProducts()).thenReturn(List.of(p));

        mockMvc.perform(get("/api/products/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].productId").value("P001"));
    }

    @Test
    void askSupport_withoutToken_staysPublicAndReturns200() throws Exception {
        when(supportService.answer("waterproof products", null))
                .thenReturn(new SupportAnswer("A waterproof product is available.", List.of()));

        mockMvc.perform(post("/api/support/ask")
                        .contentType("application/json")
                        .content("{\"question\":\"waterproof products\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.answer").value("A waterproof product is available."));
    }

    @Test
    void askSupport_withBlankQuestion_returns400WithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/support/ask")
                        .contentType("application/json")
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(supportService, never()).answer(any());
    }

    /** Task 123: read before login, and a stale token must not turn it into a 401 (which would log the user out). */
    @Test
    void supportStatus_isPublicEvenWithAnInvalidToken() throws Exception {
        when(supportService.isEnabled()).thenReturn(true);

        mockMvc.perform(get("/api/support/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));
        mockMvc.perform(get("/api/support/status").header(AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isOk());
    }

    // ---- task 090 R2: optional authentication on the support route ----

    @Test
    void askSupport_withValidToken_passesTheTokenSubjectAsMember() throws Exception {
        when(supportService.answer("where is my order", "user@example.com"))
                .thenReturn(new SupportAnswer("It shipped.", List.of()));

        mockMvc.perform(post("/api/support/ask")
                        .header(AUTHORIZATION, validAuthHeader())
                        .contentType("application/json")
                        .content("{\"question\":\"where is my order\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("It shipped."));
    }

    @Test
    void askSupport_withInvalidToken_returns401InsteadOfAnsweringAnonymously() throws Exception {
        for (String header : List.of("Bearer not-a-jwt", "Bearer ", "Basic dXNlcjpwYXNz")) {
            mockMvc.perform(post("/api/support/ask")
                            .header(AUTHORIZATION, header)
                            .contentType("application/json")
                            .content("{\"question\":\"where is my order\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.success").value(false));
        }

        verify(supportService, never()).answer(any(), any());
        verify(supportService, never()).answer(any());
    }
}
