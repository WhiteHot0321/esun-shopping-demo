package com.esun.shop.llm;

public interface LlmClient {
    String chat(String systemPrompt, String userPrompt);

    float[] embed(String text);

    /**
     * Identifies the model behind {@link #embed(String)}. Stored with every vector so vectors from different models
     * (different spaces, often different dimensions) are never compared with each other.
     */
    String embedModel();
}
