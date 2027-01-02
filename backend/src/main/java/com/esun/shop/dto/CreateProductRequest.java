package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class CreateProductRequest {
    @NotBlank
    @Size(max = 20)
    @Schema(description = "商品編號，建立後不可修改", example = "P100")
    private String productId;

    @NotBlank
    @Size(max = 100)
    @Schema(description = "商品名稱", example = "無線滑鼠")
    private String productName;

    @NotNull
    @DecimalMin("0.01")
    @Schema(description = "單價，至少 0.01", example = "590")
    private BigDecimal price;

    @NotNull
    @Min(0)
    @Schema(description = "初始庫存", example = "20")
    private Integer quantity;

    public String getProductId() {
        return productId;
    }

    public void setProductId(String productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }
}
