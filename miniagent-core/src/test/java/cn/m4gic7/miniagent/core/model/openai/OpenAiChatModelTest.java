package cn.m4gic7.miniagent.core.model.openai;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.GenerateOptions;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class OpenAiChatModelTest {
    /** 解析测试请求体以校验发送给模型的 JSON 字段。 */
    private static final ObjectMapper JSON = new ObjectMapper();
    /** 模拟模型接口的本地 HTTP 服务，每个用例结束后关闭。 */
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void sendsOpenAiRequestAndParsesToolCallsUsageAndReason() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, """
                    {"choices":[{"message":{"role":"assistant","content":"查到订单","tool_calls":[
                      {"id":"call_1","type":"function","function":{"name":"lookup","arguments":"{}"}}
                    ]},"finish_reason":"tool_calls"}],
                     "usage":{"prompt_tokens":11,"completion_tokens":7,"total_tokens":18}}
                    """);
        });
        server.start();

        OpenAiChatModel model = model("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        ToolSchema tool = new ToolSchema("lookup", "查询订单",
                Map.of("type", "object", "properties", Map.of("id", Map.of("type", "integer")),
                        "required", List.of("id")));
        var response = model.chat(new ChatRequest(List.of(Msg.system("订单助手"), Msg.user("查订单")),
                List.of(tool), new GenerateOptions(0.2, 321, 0.9)));

        assertEquals("Bearer test-secret", auth.get());
        JsonNode request = JSON.readTree(body.get());
        assertEquals("test-model", request.path("model").asText());
        assertEquals(false, request.path("stream").asBoolean());
        assertEquals("订单助手", request.path("messages").get(0).path("content").asText());
        assertEquals(321, request.path("max_tokens").asInt());
        assertEquals(0.2, request.path("temperature").asDouble());
        assertEquals("function", request.path("tools").get(0).path("type").asText());
        assertEquals("lookup", request.path("tools").get(0).path("function").path("name").asText());
        assertEquals("查到订单", response.getMessage().getTextContent());
        ToolUseBlock call = response.getMessage().getContentBlocks(ToolUseBlock.class).getFirst();
        assertEquals("call_1", call.getCallId());
        assertEquals(Map.of(), call.getInput());
        assertEquals("tool_calls", response.getFinishReason());
        assertEquals(18, response.getUsage().getTotalTokens());
    }

    @Test
    void serializesPriorToolRoundTripAndDeepSeekThinkingSetting() throws Exception {
        AtomicReference<JsonNode> requestBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            requestBody.set(JSON.readTree(exchange.getRequestBody()));
            respond(exchange, 200, """
                    {"choices":[{"message":{"role":"assistant","content":"完成"},"finish_reason":"stop"}]}
                    """);
        });
        server.start();

        var model = model("http://127.0.0.1:" + server.getAddress().getPort());
        var tool = new ToolUseBlock("call_1", "lookup", Map.of("id", 123));
        var history = List.of(Msg.system("助手"), Msg.user("查订单"), Msg.assistant(tool),
                Msg.tool(tool.success("已发货")));
        byte[] deepSeekRequest = OpenAiFormatter.encode(
                new ChatRequest(history, List.of(), GenerateOptions.DEFAULT), "test-model", "api.deepseek.com");
        assertEquals("disabled", JSON.readTree(deepSeekRequest).path("thinking").path("type").asText());
        var response = model.chat(new ChatRequest(history, List.of(), GenerateOptions.DEFAULT));

        JsonNode request = requestBody.get();
        assertFalse(request.has("thinking"));
        assertFalse(request.has("tools"));
        assertEquals(4, request.path("messages").size());
        assertEquals("assistant", request.path("messages").get(2).path("role").asText());
        assertEquals("call_1", request.path("messages").get(2).path("tool_calls").get(0).path("id").asText());
        assertEquals("{\"id\":123}", request.path("messages").get(2).path("tool_calls").get(0)
                .path("function").path("arguments").asText());
        assertEquals("tool", request.path("messages").get(3).path("role").asText());
        assertEquals("call_1", request.path("messages").get(3).path("tool_call_id").asText());
        assertEquals("已发货", request.path("messages").get(3).path("content").asText());
        assertEquals("stop", response.getFinishReason());
        assertNull(response.getUsage());
    }

    @Test
    void reportsHttpStatusWithoutLeakingResponseBody() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange ->
                respond(exchange, 401, "{\"error\":\"secret detail\"}"));
        server.start();

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> model("http://127.0.0.1:" + server.getAddress().getPort())
                        .chat(new ChatRequest(List.of(Msg.user("hello")))));
        assertTrue(error.getMessage().contains("401"));
        assertFalse(error.getMessage().contains("secret detail"));
    }

    @Test
    void validatesConfigurationAndRejectsMalformedToolArguments() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> OpenAiChatModel.builder().apiKey("k").model("m").build());
        assertThrows(IllegalArgumentException.class, () -> OpenAiChatModel.builder()
                .baseUrl("https://user:pass@example.com").apiKey("k").model("m").build());
        assertThrows(IllegalArgumentException.class, () -> OpenAiChatModel.builder()
                .baseUrl("https://example.com").apiKey("k").model("m").timeout(Duration.ZERO).build());

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> respond(exchange, 200, """
                {"choices":[{"message":{"role":"assistant","tool_calls":[
                  {"id":"c","type":"function","function":{"name":"x","arguments":"[]"}}
                ]},"finish_reason":"tool_calls"}]}
                """));
        server.start();
        assertThrows(IllegalStateException.class,
                () -> model("http://127.0.0.1:" + server.getAddress().getPort())
                        .chat(new ChatRequest(List.of(Msg.user("hello")))));
    }

    private static OpenAiChatModel model(String baseUrl) {
        return OpenAiChatModel.builder().baseUrl(baseUrl).apiKey("test-secret")
                .model("test-model").timeout(Duration.ofSeconds(3)).build();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String response)
            throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
