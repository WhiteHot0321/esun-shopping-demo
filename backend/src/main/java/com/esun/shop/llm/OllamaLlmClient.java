package com.esun.shop.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "llm.provider", havingValue = "ollama")
public class OllamaLlmClient implements LlmClient {
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final RestClient restClient;
    private final String chatModel;
    private final String embedModel;

    public OllamaLlmClient(
            @Value("${llm.ollama.base-url}") String baseUrl,
            @Value("${llm.ollama.chat-model}") String chatModel,
            @Value("${llm.ollama.embed-model}") String embedModel,
            @Value("${llm.ollama.timeout-seconds:30}") int timeoutSeconds) {
        this.chatModel = chatModel;
        this.embedModel = embedModel;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeoutSeconds * 1000);
        requestFactory.setReadTimeout(timeoutSeconds * 1000);

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public String chat(String systemPrompt, String userPrompt) {
        Map<String, Object> message = postChat(List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)), List.of());
        return (String) message.get("content");
    }

    /**
     * Ollama {@code /api/chat} with {@code tools}. The response's {@code message.tool_calls[].function} carries the
     * name and the arguments, normally as a JSON object; a JSON string (as some models emit) is parsed, anything
     * unparsable becomes an empty argument map so the tool reports a missing argument instead of failing the request.
     */
    @Override
    @SuppressWarnings("unchecked")
    public ChatResult chatWithTools(List<ChatMessage> messages, List<ToolSpec> tools) {
        List<Map<String, Object>> wireMessages = messages.stream().map(OllamaLlmClient::toWire).toList();
        List<Map<String, Object>> wireTools = tools.stream().map(tool -> Map.<String, Object>of(
                "type", "function",
                "function", Map.of(
                        "name", tool.name(),
                        "description", tool.description(),
                        "parameters", tool.parameters()))).toList();
        Map<String, Object> message = postChat(wireMessages, wireTools);
        List<ToolCall> toolCalls = new ArrayList<>();
        Object rawCalls = message.get("tool_calls");
        if (rawCalls instanceof List<?> calls) {
            for (Object rawCall : calls) {
                if (!(rawCall instanceof Map<?, ?> call) || !(call.get("function") instanceof Map<?, ?> function)) {
                    continue;
                }
                Object name = function.get("name");
                if (name instanceof String toolName && !toolName.isBlank()) {
                    toolCalls.add(new ToolCall(toolName, parseArguments(function.get("arguments"))));
                }
            }
        }
        return new ChatResult((String) message.get("content"), toolCalls);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> postChat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", chatModel);
        body.put("messages", messages);
        if (!tools.isEmpty()) {
            body.put("tools", tools);
        }
        body.put("stream", false);
        // Reasoning models such as qwen3 otherwise spend seconds "thinking" before answering (task 090);
        // Ollama ignores the flag for models without a thinking mode.
        body.put("think", false);
        try {
            Map<String, Object> response = restClient.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            if (response == null || !(response.get("message") instanceof Map<?, ?> message)) {
                throw new OllamaUnavailableException("Ollama 回應格式錯誤", null);
            }
            return (Map<String, Object>) message;
        } catch (ResourceAccessException ex) {
            if (ex.getCause() instanceof SocketTimeoutException) {
                throw new OllamaTimeoutException("Ollama 連線逾時", ex);
            }
            throw new OllamaUnavailableException("Ollama 服務無法連線", ex);
        } catch (RestClientException ex) {
            throw new OllamaUnavailableException("Ollama 服務發生錯誤", ex);
        }
    }

    private static Map<String, Object> toWire(ChatMessage message) {
        Map<String, Object> wire = new LinkedHashMap<>();
        wire.put("role", message.role());
        wire.put("content", message.content() == null ? "" : message.content());
        if (!message.toolCalls().isEmpty()) {
            wire.put("tool_calls", message.toolCalls().stream()
                    .map(call -> Map.of("function", Map.of("name", call.name(), "arguments", call.arguments())))
                    .toList());
        }
        if (message.toolName() != null) {
            wire.put("tool_name", message.toolName());
        }
        return wire;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseArguments(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, value) -> copy.put(String.valueOf(key), value));
            return copy;
        }
        if (raw instanceof String json && !json.isBlank()) {
            try {
                Object parsed = JSON.readValue(json, Object.class);
                if (parsed instanceof Map<?, ?>) {
                    return parseArguments(parsed);
                }
            } catch (JacksonException ignored) {
                // fall through: malformed arguments are treated as none
            }
        }
        return Map.of();
    }

    @Override
    public String embedModel() {
        return embedModel;
    }

    @Override
    @SuppressWarnings("unchecked")
    public float[] embed(String text) {
        Map<String, Object> body = Map.of("model", embedModel, "prompt", text);
        try {
            Map<String, Object> response = restClient.post()
                    .uri("/api/embeddings")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            List<Number> embedding = (List<Number>) response.get("embedding");
            float[] result = new float[embedding.size()];
            for (int i = 0; i < embedding.size(); i++) {
                result[i] = embedding.get(i).floatValue();
            }
            return result;
        } catch (RestClientException ex) {
            throw new EmbeddingException("Embedding 產生失敗", ex);
        }
    }
}
