package com.esun.shop.llm;

import java.util.List;

/** The assistant's reply to a tool-capable chat: either text, or one or more tool calls (or, rarely, both). */
public record ChatResult(String content, List<ToolCall> toolCalls) {
    public ChatResult {
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public boolean hasToolCalls() {
        return !toolCalls.isEmpty();
    }
}
