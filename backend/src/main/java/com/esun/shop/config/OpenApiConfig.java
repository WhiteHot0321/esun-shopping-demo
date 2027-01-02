package com.esun.shop.config;

import com.esun.shop.security.JwtAuthFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAPI metadata for the generated spec. Every operation is documented as requiring the {@code bearerAuth}
 * JWT scheme except the routes {@link JwtAuthFilter#isPublicRoute} lets through, which are marked as open, so the
 * "Authorize" button in Swagger UI reflects what the filter really enforces. Role checks (buyer / seller / admin)
 * happen inside the controllers and are described in each operation's summary/description instead.
 */
@Configuration
public class OpenApiConfig {
    static final String BEARER = "bearerAuth";
    /** ECPay requires a plain-text answer here, so the JSON envelope does not apply. */
    private static final String PLAIN_TEXT_ROUTE = "/api/payments/ecpay/callback";
    /** 409 is always a business rule, so the message depends on the operation. */
    private static final Map<String, String> CONFLICTS = Map.of(
            "POST /api/auth/register", "此 Email 已被註冊",
            "POST /api/orders", "商品庫存不足",
            "POST /api/cart/checkout", "商品庫存不足",
            "POST /api/orders/{orderId}/payment", "訂單已付款",
            "POST /api/products", "商品編號已存在",
            "POST /api/admin/products", "商品編號已存在",
            "POST /api/admin/coupons", "優惠碼已存在",
            "POST /api/products/{productId}/reviews", "每位會員對同一商品只能留下一則評論",
            "DELETE /api/member/addresses/{id}", "此地址已被訂單使用，無法刪除");

    @Bean
    public OpenAPI shoppingOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("esun-shopping API")
                        .version("1.0.0")
                        .description("購物車後端 API。回應統一為 ApiResponse {success, message, code, data}；"
                                + "錯誤以對應 HTTP 狀態碼（400/401/403/404/409/500）回傳。"
                                + "先呼叫 POST /api/auth/login 取得 token，再按右上角 Authorize 貼上（不需加 Bearer 前綴）。"))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
    }

    @Bean
    public OpenApiCustomizer bearerSecurityCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                if (!JwtAuthFilter.isPublicRoute(method.name(), path)) {
                    operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER)));
                }
            }));
        };
    }

    /**
     * Documents the errors each operation can answer with, as real response bodies. Which ones apply follows from
     * the operation itself (protected, role named in its summary, path variable, body or parameters).
     */
    @Bean
    public OpenApiCustomizer errorResponseCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> {
                if (!path.startsWith("/api/") || path.equals(PLAIN_TEXT_ROUTE)) {
                    return;
                }
                item.readOperationsMap().forEach((method, operation) -> {
                    String route = method.name() + " " + path;
                    String summary = operation.getSummary() == null ? "" : operation.getSummary();
                    boolean takesInput = operation.getRequestBody() != null
                            || (operation.getParameters() != null && !operation.getParameters().isEmpty());
                    if (takesInput) {
                        error(operation, "400", "請求內容不合法", "請求參數缺少或格式不合法");
                    }
                    if (!JwtAuthFilter.isPublicRoute(method.name(), path)) {
                        error(operation, "401", "未登入，或登入憑證已失效", "缺少登入憑證");
                    } else if (route.equals("POST /api/auth/login")) {
                        error(operation, "401", "帳號或密碼錯誤", "帳號或密碼錯誤");
                    }
                    if (summary.contains("SELLER") || summary.contains("ADMIN")) {
                        error(operation, "403", "角色不符，或資料不屬於自己", "權限不足");
                    }
                    if (path.contains("{")) {
                        error(operation, "404", "資料不存在，或不屬於自己", "找不到資源");
                    }
                    if (CONFLICTS.containsKey(route)) {
                        error(operation, "409", "與目前的資料狀態衝突", CONFLICTS.get(route));
                    }
                    error(operation, "500", "伺服器錯誤", "系統發生未預期錯誤");
                });
            });
        };
    }

    private static void error(Operation operation, String status, String description, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        body.put("code", null);
        body.put("data", null);
        // replaces what springdoc derived from GlobalExceptionHandler, which lists every handler on every operation
        operation.getResponses().addApiResponse(status, new ApiResponse().description(description)
                .content(new Content().addMediaType("application/json", new MediaType().example(body))));
    }
}
