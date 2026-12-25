package cn.m4gic7.miniagent.core.tool.mcp;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class McpToolClientTest {
    @Test
    void discoversAndCallsRemoteToolsThroughReAct() throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        try (var client = McpToolClient.connectStdio(
                Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-cp", System.getProperty("surefire.test.class.path"), Fixture.class.getName())) {
            Toolkit toolkit = new Toolkit();
            client.registerTools(toolkit, "fixture_");
            assertEquals(List.of("fixture_echo", "fixture_reject"),
                    toolkit.getSchemas().stream().map(schema -> schema.getName()).toList());
            int toolCount = toolkit.getSchemas().size();
            assertThrows(IllegalArgumentException.class, () -> client.registerTools(toolkit, "fixture_"));
            assertEquals(toolCount, toolkit.getSchemas().size());

            AtomicInteger calls = new AtomicInteger();
            var agent = ReActAgent.builder().toolkit(toolkit).model(request -> {
                if (calls.getAndIncrement() == 0) {
                    assertTrue(request.getTools().getFirst().getParameters().containsKey("properties"));
                    return new ChatResponse(Msg.assistant(new ToolUseBlock(
                            "echo-id", "fixture_echo", Map.of("text", "hello"))), null, "tool_calls");
                }
                var result = request.getMessages().getLast().getContentBlocks(ToolResultBlock.class).getFirst();
                assertFalse(result.isError());
                assertEquals("echo-id", result.getCallId());
                assertEquals("hello", result.getOutput());
                return new ChatResponse(Msg.assistant("done"), null, "stop");
            }).build();
            assertEquals(Msg.assistant("done"), agent.callBlocking(Msg.user("echo"), new RuntimeContext("u", "s")));

            var error = toolkit.execute(new ToolUseBlock("err-id", "fixture_reject", Map.of()));
            assertTrue(error.isError());
            assertEquals("err-id", error.getCallId());
            assertEquals("Rejected", error.getOutput());
        }
    }

    /** Minimal protocol peer in a separate process; no external service or credentials. */
    public static class Fixture {
        public static void main(String[] args) throws Exception {
            ObjectMapper json = new ObjectMapper();
            var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                var request = json.readTree(line);
                if (!request.has("id")) continue;
                var params = request.path("params");
                Object result;
                switch (request.path("method").asText()) {
                    case "initialize" -> result = Map.of(
                            "protocolVersion", params.path("protocolVersion").asText(),
                            "capabilities", Map.of("tools", Map.of()),
                            "serverInfo", Map.of("name", "fixture", "version", "1"));
                    case "tools/list" -> result = params.has("cursor")
                            ? Map.of("tools", List.of(definition("reject")))
                            : Map.of("tools", List.of(definition("echo")), "nextCursor", "second");
                    case "tools/call" -> {
                        boolean echo = params.path("name").asText().equals("echo") && !params.has("_meta");
                        String text = echo ? params.path("arguments").path("text").asText() : "Rejected";
                        result = Map.of("isError", !echo, "content", List.of(Map.of("type", "text", "text", text)));
                    }
                    default -> throw new IllegalStateException("Unexpected request: " + request);
                }
                System.out.println(json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", request.get("id"), "result", result)));
            }
        }

        private static Map<String, Object> definition(String name) {
            return Map.of("name", name, "description", name, "inputSchema", Map.of(
                    "type", "object", "properties", name.equals("echo")
                            ? Map.of("text", Map.of("type", "string")) : Map.of()));
        }
    }
}
