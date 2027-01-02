package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public class BulkProductRequest {
    public enum Action { DELETE, RESTOCK }

    @NotEmpty
    @Size(max = 100)
    @Schema(description = "商品編號，1 到 100 筆，不可重複；任何一筆不符就整批不執行")
    private List<String> productIds;
    @Schema(description = "DELETE 下架，RESTOCK 補貨", example = "RESTOCK")
    private Action action;
    @Schema(description = "每項商品的補貨量；action 為 RESTOCK 時必填", example = "10")
    private Integer amount;

    public List<String> getProductIds() { return productIds; }
    public void setProductIds(List<String> productIds) { this.productIds = productIds; }
    public Action getAction() { return action; }
    public void setAction(Action action) { this.action = action; }
    public Integer getAmount() { return amount; }
    public void setAmount(Integer amount) { this.amount = amount; }
}
