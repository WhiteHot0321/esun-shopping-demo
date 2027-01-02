package com.esun.shop.dto;

import com.esun.shop.model.PaymentResult;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Server-to-server callback body from the payment provider. Authenticated by {@code signature}, not by a JWT. */
public class PaymentCallbackRequest {
    @NotBlank
    @Size(max = 40)
    @Schema(description = "付款嘗試的交易編號", example = "SB0123456789ABCDEF")
    private String merchantTradeNo;

    @NotNull
    @Positive
    @Digits(integer = 10, fraction = 2)
    @Schema(description = "實際付款金額", example = "1180")
    private BigDecimal amount;

    @NotNull
    @Schema(description = "付款結果", example = "SUCCESS")
    private PaymentResult result;

    @Size(max = 64)
    @Schema(description = "付款商的交易參考編號", example = "provider-ref-1")
    private String providerRef;

    @NotBlank
    @Size(max = 128)
    @Schema(description = "以共用密鑰計算的 HMAC 簽章", example = "hmac-sha256-hex")
    private String signature;

    public String getMerchantTradeNo() { return merchantTradeNo; }
    public void setMerchantTradeNo(String merchantTradeNo) { this.merchantTradeNo = merchantTradeNo; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public PaymentResult getResult() { return result; }
    public void setResult(PaymentResult result) { this.result = result; }
    public String getProviderRef() { return providerRef; }
    public void setProviderRef(String providerRef) { this.providerRef = providerRef; }
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
}
