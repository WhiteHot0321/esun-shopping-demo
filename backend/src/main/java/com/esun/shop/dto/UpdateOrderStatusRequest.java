package com.esun.shop.dto;

import com.esun.shop.model.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public class UpdateOrderStatusRequest {
    @NotNull(message = "目標狀態不可為空")
    @Schema(description = "目標狀態；只能依狀態機往下走", example = "CONFIRMED")
    private OrderStatus status;

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }
}
