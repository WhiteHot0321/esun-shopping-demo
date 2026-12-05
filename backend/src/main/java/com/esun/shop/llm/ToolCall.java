package com.esun.shop.llm;

import java.util.Map;

/**
 * A tool call requested by the model. {@code arguments} is untrusted model output: tool implementations read only
 * the keys they define and ignore everything else.
 */
public record ToolCall(String name, Map<String, Object> arguments) {
    public ToolCall {
        arguments = arguments == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(arguments));
    }
}
