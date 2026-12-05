package com.esun.shop.llm;

import java.util.Map;

/** A function the model may call: name, description and a JSON-schema object describing its parameters. */
public record ToolSpec(String name, String description, Map<String, Object> parameters) {
}
