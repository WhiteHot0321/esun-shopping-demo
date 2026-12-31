package com.esun.shop.llm;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A product/FAQ row or policy chunk as seen by {@link EmbeddingIndexRunner}, before it becomes a
 * {@link com.esun.shop.model.DocEmbedding} row. {@code updatedAt} is null for policy chunks, which have no row of
 * their own; their content is compared instead.
 */
public record IndexableDoc(String sourceType, String sourceId, String content, LocalDateTime updatedAt) {
    /** The text of a product, both as indexed for retrieval and as shown to the model with current values. */
    public static String productContent(String name, BigDecimal price, int quantity) {
        return "商品名稱：%s；價格：NT$%s；庫存：%d 件".formatted(name, price.toPlainString(), quantity);
    }
}
