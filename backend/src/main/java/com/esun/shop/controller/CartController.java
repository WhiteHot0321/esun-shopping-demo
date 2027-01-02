package com.esun.shop.controller;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.esun.shop.dto.ApiResponse;
import com.esun.shop.dto.CouponPreview;
import com.esun.shop.repository.CartRepository.CartItem;
import com.esun.shop.service.CartService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "購物車 Cart", description = "登入會員自己的伺服器端購物車")
@RestController
@RequestMapping("/api/cart")
public class CartController {
    private final CartService service;

    public CartController(CartService service) {
        this.service = service;
    }

    @Operation(summary = "列出我的購物車")
    @GetMapping
    public ApiResponse<List<CartItem>> list(HttpServletRequest request) {
        return ApiResponse.ok(service.list(email(request)));
    }

    @Operation(summary = "加入商品到購物車")
    @PostMapping("/add")
    public ApiResponse<CartItem> add(@Valid @RequestBody AddItemRequest body, HttpServletRequest request) {
        return ApiResponse.ok(service.add(email(request), body.productId().trim(), body.quantity()));
    }

    @Operation(summary = "修改購物車項目數量")
    @PutMapping("/items/{itemId}")
    public ApiResponse<CartItem> update(@PathVariable long itemId,
            @Valid @RequestBody QuantityRequest body, HttpServletRequest request) {
        return ApiResponse.ok(service.update(email(request), itemId, body.quantity()));
    }

    @Operation(summary = "刪除單一購物車項目")
    @DeleteMapping("/items/{itemId}")
    public ApiResponse<Void> delete(@PathVariable long itemId, HttpServletRequest request) {
        service.delete(email(request), itemId);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "清空購物車")
    @DeleteMapping
    public ApiResponse<Void> clear(HttpServletRequest request) {
        service.clear(email(request));
        return ApiResponse.ok(null);
    }

    @Operation(summary = "購物車結帳（建立訂單；requestId 提供冪等）")
    @PostMapping("/checkout")
    public ApiResponse<Map<String, String>> checkout(@Valid @RequestBody CheckoutRequest body,
            HttpServletRequest request) {
        String orderId = service.checkout(email(request), body.requestId(), body.shippingAddressId(), body.couponCode());
        return ApiResponse.ok(Map.of("orderId", orderId));
    }

    /** Advisory discount preview for the caller's own server-side cart; nothing is reserved or consumed. */
    @Operation(summary = "預覽優惠碼折扣（不保留、不消耗）")
    @PostMapping("/coupon-preview")
    public ApiResponse<CouponPreview> couponPreview(@Valid @RequestBody CouponPreviewRequest body,
            HttpServletRequest request) {
        return ApiResponse.ok(service.previewCoupon(email(request), body.code()));
    }

    private String email(HttpServletRequest request) {
        return (String) request.getAttribute("authenticatedEmail");
    }

    // Integer + @NotNull, not int: Jackson 3 fails on null/missing primitives during deserialization
    // (FAIL_ON_NULL_FOR_PRIMITIVES defaults to true), which would bypass Bean Validation and return the
    // generic "malformed request" message. Keeps the quantity-specific 400 that Jackson 2 produced (task 088).
    public record AddItemRequest(
            @NotBlank @Size(max = 20) @Schema(description = "商品編號", example = "P001") String productId,
            @NotNull(message = "購物車數量必須大於 0") @Positive(message = "購物車數量必須大於 0") @Schema(description = "要加入的數量，至少 1", example = "1") Integer quantity) {}

    public record QuantityRequest(
            @NotNull(message = "購物車數量必須大於 0") @Positive(message = "購物車數量必須大於 0") @Schema(description = "新的數量，至少 1", example = "3") Integer quantity) {}

    public record CheckoutRequest(
            @NotBlank
            @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
            @Schema(description = "冪等鍵（小寫 UUID）；同一個值重送只會建立一筆訂單", example = "3f2504e0-4f89-41d3-9a0c-0305e82c3301") String requestId,
            @Positive(message = "收件地址編號必須大於 0") @Schema(description = "收件地址編號；省略時使用預設地址", example = "1") Long shippingAddressId,
            @Size(max = 32, message = "優惠碼長度不可超過 32") @Schema(description = "優惠碼，可省略", example = "WELCOME100") String couponCode) {}

    public record CouponPreviewRequest(@NotBlank @Size(max = 32, message = "優惠碼長度不可超過 32") @Schema(description = "要試算的優惠碼", example = "WELCOME100") String code) {}
}
