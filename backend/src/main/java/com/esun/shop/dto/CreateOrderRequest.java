package com.esun.shop.dto;

import com.esun.shop.model.PayStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public class CreateOrderRequest {
    @NotBlank
    @Pattern(regexp = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    @Schema(description = "冪等鍵（小寫 UUID）；同一個值重送只會建立一筆訂單", example = "3f2504e0-4f89-41d3-9a0c-0305e82c3301")
    private String requestId;

    @Size(max = 100)
    @Schema(description = "已不使用，會被忽略；買家一律取自 token")
    private String memberId;

    /** Accepted only for backward compatibility and ignored: orders always start PENDING (see PaymentCallbackService). */
    @Schema(description = "已不使用，會被忽略；新訂單一律為 PENDING")
    private PayStatus payStatus;

    @Positive(message = "收件地址編號必須大於 0")
    @Schema(description = "收件地址編號；省略時使用預設地址", example = "1")
    private Long shippingAddressId;

    /** Optional discount code; the server prices the discount, the client only names the code. */
    @Size(max = 32)
    @Schema(description = "優惠碼，可省略", example = "WELCOME100")
    private String couponCode;

    @Valid
    @NotEmpty
    @Schema(description = "訂購的商品，至少一項")
    private List<OrderItemRequest> items;

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }

    public PayStatus getPayStatus() {
        return payStatus;
    }

    public void setPayStatus(PayStatus payStatus) {
        this.payStatus = payStatus;
    }

    public Long getShippingAddressId() {
        return shippingAddressId;
    }

    public void setShippingAddressId(Long shippingAddressId) {
        this.shippingAddressId = shippingAddressId;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public void setCouponCode(String couponCode) {
        this.couponCode = couponCode;
    }

    public List<OrderItemRequest> getItems() {
        return items;
    }

    public void setItems(List<OrderItemRequest> items) {
        this.items = items;
    }
}
