package com.esun.shop.integration;

import com.esun.shop.model.Member;
import com.esun.shop.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every endpoint x every caller (anonymous, BUYER, SELLER, ADMIN) through the real filter, controllers, services and
 * MySQL. Replaces the 86/86 run of the deleted codex/phase30-rbac branch as the evidence for role checks.
 *
 * <p>Each row sends a well-formed request aimed at something that does not exist, so a caller who passes the role check
 * gets the service's own answer (404, 400 ...) and a caller who does not gets 401 or 403. Ownership between two members
 * of the same role is covered by the feature tests, not here.
 *
 * <p>{@link #matrixListsEveryEndpoint()} fails when an endpoint is added without a row.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class RbacMatrixIntegrationTest extends AbstractMySqlIntegrationTest {
    private static final String MISSING = "RBAC-NONE";
    private static final String MISSING_ID = "999999999";
    private static final String UUID_0 = "00000000-0000-0000-0000-000000000000";
    private static final String MULTIPART = "<multipart>";
    private static final String FORM = "<form>";

    /** Expected status per caller. {@code body}: JSON, {@link #MULTIPART}, {@link #FORM} or null. */
    record Row(String method, String path, String body, int anonymous, int buyer, int seller, int admin) {
        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    /** No token needed; a role never changes the answer. */
    private static Row open(String method, String path, String body, int expected) {
        return new Row(method, path, body, expected, expected, expected, expected);
    }

    /** Any signed-in member, always acting on their own data. */
    private static Row member(String method, String path, String body, int expected) {
        return new Row(method, path, body, 401, expected, expected, expected);
    }

    private static Row seller(String method, String path, String body, int expected) {
        return new Row(method, path, body, 401, 403, expected, expected);
    }

    private static Row admin(String method, String path, String body, int expected) {
        return new Row(method, path, body, 401, 403, 403, expected);
    }

    private static final String ADDRESS =
            "{\"label\":\"L\",\"receiverName\":\"R\",\"phone\":\"0900000000\",\"postalCode\":\"100\",\"address\":\"A\"}";
    private static final String COUPON_UPDATE = "{\"active\":false,\"expiresAt\":\"2099-01-01T00:00:00\"}";
    // expiresAt before startsAt: passes bean validation, then the service refuses it, so no coupon is created
    private static final String COUPON_CREATE = "{\"code\":\"RBAC-NONE\",\"discountType\":\"FIXED\",\"discountValue\":1,"
            + "\"startsAt\":\"2099-01-02T00:00:00\",\"expiresAt\":\"2099-01-01T00:00:00\"}";
    // P001 is a seeded product, so a caller who passes the role check gets 409 and nothing is created
    private static final String EXISTING_PRODUCT = "{\"productId\":\"P001\",\"productName\":\"N\",\"price\":1,\"quantity\":0}";

    static Stream<Row> rows() {
        return Stream.of(
                // --- public ---
                open("POST", "/api/auth/register", "{\"email\":\"not-an-email\",\"password\":\"x\"}", 400),
                open("POST", "/api/auth/login", "{\"email\":\"rbac-nobody@example.com\",\"password\":\"password123\"}", 401),
                open("POST", "/api/auth/forgot-password", "{\"email\":\"rbac-nobody@example.com\"}", 200),
                open("POST", "/api/auth/reset-password", "{\"token\":\"none\",\"newPassword\":\"password123\"}", 400),
                open("GET", "/api/products/available", null, 200),
                open("GET", "/api/products/{productId}/reviews", null, 404),
                open("GET", "/api/products/{productId}/recommendations", null, 404),
                open("POST", "/api/support/ask", "{\"question\":\"\"}", 400),
                // authenticated by signature, not by JWT; the test profile has no payment provider
                open("POST", "/api/payments/callback",
                        "{\"merchantTradeNo\":\"X\",\"amount\":1,\"result\":\"SUCCESS\",\"signature\":\"x\"}", 503),
                open("POST", "/api/payments/ecpay/callback", FORM, 400),

                // --- any member, own data only ---
                member("POST", "/api/auth/change-password",
                        "{\"currentPassword\":\"wrong-password\",\"newPassword\":\"password123\"}", 400),
                member("GET", "/api/member/profile", null, 200),
                member("PUT", "/api/member/profile", "{\"displayName\":\"D\",\"phone\":\"0900000000\"}", 200),
                member("GET", "/api/member/addresses", null, 200),
                member("POST", "/api/member/addresses", ADDRESS, 200),
                member("PUT", "/api/member/addresses/{id}", ADDRESS, 404),
                member("DELETE", "/api/member/addresses/{id}", null, 404),
                member("POST", "/api/member/addresses/{id}/set-default", null, 404),
                member("GET", "/api/cart", null, 200),
                member("DELETE", "/api/cart", null, 200),
                member("POST", "/api/cart/add", "{\"productId\":\"" + MISSING + "\",\"quantity\":1}", 404),
                member("PUT", "/api/cart/items/{itemId}", "{\"quantity\":1}", 404),
                member("DELETE", "/api/cart/items/{itemId}", null, 404),
                member("POST", "/api/cart/checkout", "{\"requestId\":\"" + UUID_0 + "\"}", 400),
                member("POST", "/api/cart/coupon-preview", "{\"code\":\"" + MISSING + "\"}", 400),
                member("GET", "/api/orders", null, 200),
                member("POST", "/api/orders", "{\"requestId\":\"" + UUID_0 + "\",\"items\":[]}", 400),
                member("GET", "/api/orders/{orderId}", null, 404),
                member("POST", "/api/orders/{orderId}/cancel", null, 404),
                member("POST", "/api/orders/{orderId}/payment", null, 503),
                member("POST", "/api/payments/{merchantTradeNo}/sandbox-result", "{\"result\":\"SUCCESS\"}", 404),
                member("GET", "/api/recommendations", null, 200),
                member("POST", "/api/products/{productId}/reviews", "{\"rating\":5,\"content\":\"C\"}", 404),
                member("GET", "/api/reviews/mine/{productId}", null, 200),
                member("PUT", "/api/reviews/{reviewId}", "{\"rating\":5,\"content\":\"C\"}", 404),
                member("DELETE", "/api/reviews/{reviewId}", null, 404),

                // --- SELLER and ADMIN ---
                seller("POST", "/api/products", EXISTING_PRODUCT, 409),
                seller("POST", "/api/admin/products", EXISTING_PRODUCT, 409),
                seller("GET", "/api/admin/products", null, 200),
                seller("GET", "/api/admin/products/search", null, 200),
                seller("GET", "/api/seller/products/search", null, 200),
                seller("GET", "/api/admin/products/{productId}", null, 404),
                seller("PUT", "/api/admin/products/{productId}", "{\"productName\":\"N\",\"price\":1}", 404),
                seller("DELETE", "/api/admin/products/{productId}", null, 404),
                seller("POST", "/api/admin/products/{productId}/restock?amount=1", null, 404),
                // the service answers 403 for "missing or not yours"; bulkRoleCheckIsSeparateFromOwnership tells them apart
                seller("POST", "/api/admin/products/bulk", "{\"productIds\":[\"" + MISSING + "\"],\"action\":\"DELETE\"}", 403),
                seller("POST", "/api/seller/products/bulk", "{\"productIds\":[\"" + MISSING + "\"],\"action\":\"DELETE\"}", 403),
                seller("POST", "/api/admin/products/{productId}/images", MULTIPART, 404),
                seller("POST", "/api/seller/products/{productId}/images", MULTIPART, 404),
                seller("DELETE", "/api/admin/products/{productId}/images/{fileName}", null, 404),
                seller("DELETE", "/api/seller/products/{productId}/images/{fileName}", null, 404),
                seller("GET", "/api/seller/orders", null, 200),
                seller("GET", "/api/admin/orders", null, 200),
                seller("GET", "/api/seller/orders/{orderId}", null, 404),
                seller("GET", "/api/admin/orders/{orderId}", null, 404),
                seller("POST", "/api/seller/orders/{orderId}/status", "{\"status\":\"CONFIRMED\"}", 404),
                seller("POST", "/api/admin/orders/{orderId}/status", "{\"status\":\"CONFIRMED\"}", 404),
                seller("GET", "/api/seller/reviews", null, 200),
                seller("POST", "/api/seller/reviews/{reviewId}/hide", null, 404),
                seller("POST", "/api/seller/reviews/{reviewId}/restore", null, 404),

                // --- ADMIN only ---
                admin("GET", "/api/admin/audit-logs", null, 200),
                admin("GET", "/api/admin/dashboard", null, 200),
                admin("GET", "/api/admin/members", null, 200),
                admin("PATCH", "/api/admin/members/{id}/role", "{\"role\":\"BUYER\"}", 404),
                admin("POST", "/api/admin/members/{id}/disable", null, 404),
                admin("POST", "/api/admin/members/{id}/enable", null, 404),
                admin("GET", "/api/admin/coupons", null, 200),
                admin("POST", "/api/admin/coupons", COUPON_CREATE, 400),
                admin("PUT", "/api/admin/coupons/{id}", COUPON_UPDATE, 404),
                admin("POST", "/api/admin/coupons/{id}/active", "{\"active\":false}", 404));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwtService;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    @BeforeEach
    void seedOneMemberPerRole() {
        for (Member.Role role : Member.Role.values()) {
            jdbc.update("INSERT IGNORE INTO member (email, password_hash, role) VALUES (?, 'integration-test', ?)",
                    email(role), role.name());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void everyCallerGetsTheExpectedStatus(Row row) throws Exception {
        assertThat(List.of(call(row, null), call(row, Member.Role.BUYER), call(row, Member.Role.SELLER),
                call(row, Member.Role.ADMIN)))
                .as("%s as anonymous, BUYER, SELLER, ADMIN", row)
                .containsExactly(row.anonymous(), row.buyer(), row.seller(), row.admin());
    }

    /** A new endpoint must be given a row above, i.e. someone has to decide who may call it. */
    @Test
    void matrixListsEveryEndpoint() {
        TreeSet<String> actual = mappings.getHandlerMethods().entrySet().stream()
                .filter(e -> isOurs(e.getValue()))
                .flatMap(e -> e.getKey().getMethodsCondition().getMethods().stream()
                        .flatMap(m -> e.getKey().getPatternValues().stream().map(p -> m + " " + p)))
                .collect(Collectors.toCollection(TreeSet::new));
        TreeSet<String> listed = rows().map(r -> r.method() + " " + r.path().replaceAll("\\?.*", ""))
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(listed).isEqualTo(actual);
        assertThat(rows().count()).as("no endpoint is listed twice").isEqualTo(listed.size());
    }

    /** Both refusals are 403 on the bulk route, so check the reason: BUYER stops at the role, SELLER at ownership. */
    @Test
    void bulkRoleCheckIsSeparateFromOwnership() throws Exception {
        Row bulk = rows().filter(r -> r.path().equals("/api/seller/products/bulk")).findFirst().orElseThrow();
        assertThat(body(bulk, Member.Role.BUYER)).contains("權限不足");
        assertThat(body(bulk, Member.Role.SELLER)).contains("商品不存在或無權管理");
        assertThat(body(bulk, Member.Role.ADMIN)).contains("商品不存在或無權管理");
    }

    private static boolean isOurs(HandlerMethod method) {
        return method.getBeanType().getPackageName().startsWith("com.esun.shop.controller");
    }

    private int call(Row row, Member.Role role) throws Exception {
        return mvc.perform(request(row, role)).andReturn().getResponse().getStatus();
    }

    private String body(Row row, Member.Role role) throws Exception {
        return mvc.perform(request(row, role)).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private AbstractMockHttpServletRequestBuilder<?> request(Row row, Member.Role role) {
        long variables = Arrays.stream(row.path().split("\\{", -1)).count() - 1;
        String value = row.path().contains("{id}") || row.path().contains("{itemId}") || row.path().contains("{reviewId}")
                ? MISSING_ID : MISSING;
        Object[] values = java.util.Collections.nCopies((int) variables, value).toArray();

        AbstractMockHttpServletRequestBuilder<?> builder;
        if (MULTIPART.equals(row.body())) {
            byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
            builder = MockMvcRequestBuilders.multipart(row.path(), values)
                    .file(new MockMultipartFile("images", "a.png", "image/png", png));
        } else {
            builder = MockMvcRequestBuilders.request(HttpMethod.valueOf(row.method()), row.path(), values);
            if (FORM.equals(row.body())) {
                builder.contentType(MediaType.APPLICATION_FORM_URLENCODED).param("MerchantTradeNo", "X");
            } else if (row.body() != null) {
                builder.contentType(MediaType.APPLICATION_JSON).content(row.body());
            }
        }
        if (role != null) {
            Integer version = jdbc.queryForObject("SELECT token_version FROM member WHERE email = ?", Integer.class,
                    email(role));
            builder.header("Authorization", "Bearer " + jwtService.generateToken(email(role), role, version));
        }
        return builder;
    }

    private static String email(Member.Role role) {
        return "rbac-" + role.name().toLowerCase() + "@example.com";
    }
}
