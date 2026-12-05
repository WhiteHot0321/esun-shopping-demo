package com.esun.shop.llm;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Wire format of {@link OllamaLlmClient#chatWithTools} against a local HTTP stub standing in for Ollama's
 * {@code /api/chat} (task 090 R2): what is sent (tools, think=false, assistant tool calls, tool results) and how
 * {@code message.tool_calls} is parsed.
 */
class OllamaLlmClientTest {
    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final AtomicReference<String> lastRequest = new AtomicReference<>();
    private final AtomicReference<String> nextResponse = new AtomicReference<>();
    private HttpServer server;
    private OllamaLlmClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/chat", exchange -> {
            lastRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = nextResponse.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new OllamaLlmClient("http://127.0.0.1:" + server.getAddress().getPort(), "qwen3:8b", "bge-m3", 5);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsToolsAndConversationAndParsesObjectArguments() throws Exception {
        nextResponse.set("""
                {"message":{"role":"assistant","content":"",
                  "tool_calls":[{"function":{"name":"get_order_status","arguments":{"order_id":"O1","member_id":"x"}}}]}}
                """);
        ToolSpec spec = new ToolSpec("get_order_status", "desc", Map.of("type", "object"));
        List<ChatMessage> messages = List.of(
                ChatMessage.system("sys"),
                ChatMessage.user("q"),
                ChatMessage.assistant("", List.of(new ToolCall("list_my_recent_orders", Map.of("limit", 2)))),
                ChatMessage.tool("list_my_recent_orders", "{\"orders\":[]}"));

        ChatResult result = client.chatWithTools(messages, List.of(spec));

        // Parsed as-is; ignoring member_id is the tool's job, not the client's.
        assertThat(result.toolCalls()).containsExactly(
                new ToolCall("get_order_status", Map.of("order_id", "O1", "member_id", "x")));
        JsonNode sent = mapper.readTree(lastRequest.get());
        assertThat(sent.path("model").asText()).isEqualTo("qwen3:8b");
        assertThat(sent.path("stream").asBoolean(true)).isFalse();
        assertThat(sent.path("think").asBoolean(true)).isFalse();
        assertThat(sent.path("tools").get(0).path("type").asText()).isEqualTo("function");
        assertThat(sent.path("tools").get(0).path("function").path("name").asText()).isEqualTo("get_order_status");
        JsonNode wire = sent.path("messages");
        assertThat(wire.get(2).path("tool_calls").get(0).path("function").path("arguments").path("limit").asInt())
                .isEqualTo(2);
        assertThat(wire.get(3).path("role").asText()).isEqualTo("tool");
        assertThat(wire.get(3).path("tool_name").asText()).isEqualTo("list_my_recent_orders");
        assertThat(wire.get(3).path("content").asText()).isEqualTo("{\"orders\":[]}");
    }

    @Test
    void omitsToolsWhenNoneAreOfferedAndReturnsText() throws Exception {
        nextResponse.set("{\"message\":{\"role\":\"assistant\",\"content\":\"答案\"}}");

        ChatResult result = client.chatWithTools(List.of(ChatMessage.user("q")), List.of());

        assertThat(result.content()).isEqualTo("答案");
        assertThat(result.hasToolCalls()).isFalse();
        assertThat(mapper.readTree(lastRequest.get()).has("tools")).isFalse();
    }

    @Test
    void parsesStringArgumentsAndDropsMalformedCalls() {
        nextResponse.set("""
                {"message":{"role":"assistant","content":"","tool_calls":[
                  {"function":{"name":"list_my_recent_orders","arguments":"{\\"limit\\":3}"}},
                  {"function":{"name":"get_order_status","arguments":"not json"}},
                  {"function":{"arguments":{}}},
                  "garbage"]}}
                """);

        ChatResult result = client.chatWithTools(List.of(ChatMessage.user("q")), List.of());

        assertThat(result.toolCalls()).containsExactly(
                new ToolCall("list_my_recent_orders", Map.of("limit", 3)),
                new ToolCall("get_order_status", Map.of()));
    }

    /**
     * 090-JSON-01: Jackson 3 (Spring Boot 4) rejects trailing tokens by default. A string-form argument with extra
     * tokens after the JSON object is therefore treated as no arguments (Jackson 2 used to read the first object).
     * The owner accepted this stricter behaviour (same as 088-JSON-03); it never throws and the member binding is
     * unaffected, because the member never comes from the arguments.
     */
    @Test
    void stringArgumentsWithTrailingTokensBecomeEmptyWhileWellFormedFormsStillParse() {
        nextResponse.set("""
                {"message":{"role":"assistant","content":"","tool_calls":[
                  {"function":{"name":"list_my_recent_orders","arguments":"{\\"limit\\":3} trailing"}},
                  {"function":{"name":"get_order_status","arguments":"{\\"order_id\\":\\"O1\\"} {}"}},
                  {"function":{"name":"list_my_recent_orders","arguments":"{\\"limit\\":2}"}},
                  {"function":{"name":"get_order_status","arguments":{"order_id":"O2"}}}]}}
                """);

        ChatResult result = client.chatWithTools(List.of(ChatMessage.user("q")), List.of());

        assertThat(result.toolCalls()).containsExactly(
                new ToolCall("list_my_recent_orders", Map.of()),
                new ToolCall("get_order_status", Map.of()),
                new ToolCall("list_my_recent_orders", Map.of("limit", 2)),
                new ToolCall("get_order_status", Map.of("order_id", "O2")));
    }

    @Test
    void plainChatStillWorksAndSendsNoTools() throws Exception {
        nextResponse.set("{\"message\":{\"role\":\"assistant\",\"content\":\"hi\"}}");

        assertThat(client.chat("sys", "q")).isEqualTo("hi");
        JsonNode sent = mapper.readTree(lastRequest.get());
        assertThat(sent.has("tools")).isFalse();
        assertThat(sent.path("messages").size()).isEqualTo(2);
    }

    @Test
    void responseWithoutMessageIsAnLlmError() {
        nextResponse.set("{}");

        assertThatThrownBy(() -> client.chatWithTools(List.of(ChatMessage.user("q")), List.of()))
                .isInstanceOf(LlmException.class);
    }
}
