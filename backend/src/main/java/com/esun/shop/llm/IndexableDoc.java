package com.esun.shop.llm;

import java.time.LocalDateTime;

/**
 * A product/FAQ row or policy chunk as seen by {@link EmbeddingIndexRunner}, before it becomes a
 * {@link com.esun.shop.model.DocEmbedding} row. {@code updatedAt} is null for policy chunks, which have no row of
 * their own; their content is compared instead.
 */
public record IndexableDoc(String sourceType, String sourceId, String content, LocalDateTime updatedAt) {
}
