package com.esun.shop.llm;

import java.util.List;

public interface LlmClient {
    String chat(String systemPrompt, String userPrompt);

    /**
     * One model turn of a tool-capable chat (task 090 R2). The caller owns the conversation: it appends the returned
     * assistant message and the tool results, and decides how many rounds to allow. Passing no tools asks for a
     * plain answer.
     */
    ChatResult chatWithTools(List<ChatMessage> messages, List<ToolSpec> tools);

    float[] embed(String text);

    /**
     * Identifies the model behind {@link #embed(String)}. Stored with every vector so vectors from different models
     * (different spaces, often different dimensions) are never compared with each other.
     */
    String embedModel();

    /**
     * True only for {@code llm.provider=none}: the deployment has no support assistant, so nothing should be indexed
     * or asked. This is a configuration choice, not an outage; an unreachable model is an {@link LlmException}.
     */
    default boolean isDisabled() {
        return false;
    }
}
