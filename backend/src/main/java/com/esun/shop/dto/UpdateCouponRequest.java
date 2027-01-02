package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;

/** Full replacement of the only mutable coupon fields. A null totalQuota means unlimited. */
public record UpdateCouponRequest(
        @NotNull(message = "請指定啟用狀態") @Schema(description = "是否啟用", example = "true") Boolean active,
        @NotNull(message = "請輸入到期時間") @Schema(description = "到期時間（伺服器時區）", example = "2027-12-31T23:59:59") LocalDateTime expiresAt,
        @Positive(message = "總發行量必須大於 0") @Schema(description = "總發行量；省略代表不限", example = "1000") Integer totalQuota) {
}
