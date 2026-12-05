package com.esun.shop.llm;

import java.util.List;

/**
 * One message of a tool-capable chat (task 090 R2).
 *
 * @param role      {@code system}, {@code user}, {@code assistant} or {@code tool}
 * @param content   message text; for a {@code tool} message, the tool's JSON result
 * @param toolCalls tool calls the assistant asked for (assistant messages only, otherwise empty)
 * @param toolName  name of the tool whose result this is ({@code tool} messages only, otherwise null)
 */
public record ChatMessage(String role, String content, List<ToolCall> toolCalls, String toolName) {
    public ChatMessage {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ChatMessage system(String content) {
        return new ChatMessage("system", content, List.of(), null);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content, List.of(), null);
    }

    public static ChatMessage assistant(String content, List<ToolCall> toolCalls) {
        return new ChatMessage("assistant", content == null ? "" : content, toolCalls, null);
    }

    public static ChatMessage tool(String toolName, String jsonResult) {
        return new ChatMessage("tool", jsonResult, List.of(), toolName);
    }
}
