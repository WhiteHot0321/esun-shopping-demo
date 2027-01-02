package com.esun.shop.dto;

import com.esun.shop.model.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Admin request to issue a coupon. PERCENT discountValue is a whole percentage (1-99); FIXED is whole dollars.
 * Rule fields are immutable once created; see {@link UpdateCouponRequest} for what can change afterwards.
 */
public record CreateCouponRequest(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{3,32}$", message = "優惠碼需為 3-32 位英數、底線或連字號")
        @Schema(description = "優惠碼，3 到 32 位英數、底線或連字號", example = "WELCOME100") String code,
        @NotNull(message = "請選擇折扣類型") @Schema(description = "PERCENT 為百分比，FIXED 為固定金額", example = "FIXED") DiscountType discountType,
        @NotNull @DecimalMin(value = "1", message = "折扣值至少為 1") @Digits(integer = 10, fraction = 0, message = "折扣值必須為整數")
        @Schema(description = "PERCENT 為 1 到 99；FIXED 為折抵元數", example = "100") BigDecimal discountValue,
        @DecimalMin(value = "1", message = "折扣上限至少為 1") @Digits(integer = 10, fraction = 0, message = "折扣上限必須為整數")
        @Schema(description = "折扣上限（元），可省略", example = "200") BigDecimal maxDiscount,
        @DecimalMin(value = "0", message = "最低消費不可為負") @Digits(integer = 10, fraction = 2, message = "最低消費格式不合法")
        @Schema(description = "最低消費（元），可省略", example = "500") BigDecimal minOrderAmount,
        @Positive(message = "總發行量必須大於 0") @Schema(description = "總發行量；省略代表不限", example = "1000") Integer totalQuota,
        @Positive(message = "每人使用上限必須大於 0") @Schema(description = "每位會員可使用次數；省略時為 1", example = "1") Integer perMemberLimit,
        @NotNull(message = "請輸入開始時間") @Schema(description = "開始時間（伺服器時區）", example = "2027-01-01T00:00:00") LocalDateTime startsAt,
        @NotNull(message = "請輸入到期時間") @Schema(description = "到期時間（伺服器時區）", example = "2027-12-31T23:59:59") LocalDateTime expiresAt) {
}
