package cn.m4gic7.miniagent.harness;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.compress.CompressionPipeline;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import java.util.ArrayList;
import java.util.Arrays;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HarnessAgentTest {
    /** JUnit 为每个用例创建的临时工作区，用于隔离技能文件和参考资料。 */
    @TempDir
    Path workspace;

    /** 同一构建器依次使用模型窗口、关闭压缩、覆盖窗口；每次构建独立生效。 */
    @Test
    void forwardsCompressionSettings() throws Exception {
        List<Integer> sizes = new ArrayList<>();
        ChatModel model = new ChatModel() {
            @Override
            public int getContextWindowSize() {
                return 50;
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                sizes.add(request.getMessages().size());
                return new ChatResponse(Msg.assistant("ok"), null, "stop");
            }
        };
        HarnessAgent.Builder builder = HarnessAgent.builder().workspace(workspace).model(model);
        CompressionPipeline custom = CompressionPipeline.builder().contextWindow(500)
                .add(ctx -> fail("自定义窗口足够，不应触发压缩")).build();
        for (int i = 0; i < 3; i++) {
            if (i == 1) builder.compression(custom).disableCompression();
            if (i == 2) builder.compression(custom);
            RuntimeContext context = new RuntimeContext("u", "session" + i);
            try (HarnessAgent agent = builder.build()) {
                agent.callBlocking(Msg.user("first"), context);
                agent.callBlocking(Msg.user("next"), context);
            }
        }
        assertEquals(Arrays.asList(1, 1, 1, 3, 1, 3), sizes);
    }

    @Test
    void discoversSkillReadsReferenceAndCallsMcp() throws Exception {
        Path skill = workspace.resolve("skills/demo");
        Files.createDirectories(skill.resolve("references"));
        Files.writeString(skill.resolve("SKILL.md"), "---\nname: demo\ndescription: Echo helper\n---\nRead references/guide.md first.\n");
        Files.writeString(skill.resolve("references/guide.md"), "hello from reference");
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        AtomicInteger round = new AtomicInteger();
        RuntimeContext context = new RuntimeContext("user", "session");
        var agent = HarnessAgent.builder().workspace(workspace)
                .mcpStdio("test_", Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                        "-cp", System.getProperty("surefire.test.class.path"), Fixture.class.getName())
                .model(request -> switch (round.getAndIncrement()) {
                    case 0 -> {
                        String prompt = request.getMessages().getFirst().getTextContent();
                        assertTrue(prompt.contains("demo: Echo helper"));
                        assertFalse(prompt.contains("guide.md"));
                        assertTrue(request.getTools().stream().anyMatch(tool -> tool.getName().equals("test_echo")));
                        yield tool("body", "load_skill", Map.of("name", "demo"));
                    }
                    case 1 -> {
                        assertEquals("Read references/guide.md first.\n", output(request.getMessages().getLast()));
                        yield tool("forbidden", "read_skill_resource", Map.of("name", "demo", "path", "references/../SKILL.md"));
                    }
                    case 2 -> {
                        assertTrue(request.getMessages().getLast().getContentBlocks(ToolResultBlock.class).getFirst().isError());
                        yield tool("ref", "read_skill_resource", Map.of("name", "demo", "path", "references/guide.md"));
                    }
                    case 3 -> {
                        String text = output(request.getMessages().getLast());
                        assertEquals("hello from reference", text);
                        yield tool("echo", "test_echo", Map.of("text", text));
                    }
                    case 4 -> new ChatResponse(Msg.assistant(output(request.getMessages().getLast())), null, "stop");
                    default -> throw new AssertionError("Unexpected model call");
                }).build();
        try (agent) {
            assertEquals("hello from reference", agent.callBlocking(Msg.user("echo"), context).getTextContent());
        }
        assertThrows(IllegalStateException.class, () -> agent.callBlocking(Msg.user("again"), context));
    }

    @Test
    void workspaceWithoutSkillsOrMcpWorks() throws Exception {
        try (var agent = HarnessAgent.builder().workspace(workspace).model(request -> {
            assertTrue(request.getTools().isEmpty());
            assertEquals(List.of(Msg.user("hello")), request.getMessages());
            return new ChatResponse(Msg.assistant("ok"), null, "stop");
        }).build()) {
            assertEquals("ok", agent.callBlocking(Msg.user("hello"), new RuntimeContext("u", "s")).getTextContent());
        }
    }

    private static ChatResponse tool(String id, String name, Map<String, Object> args) {
        return new ChatResponse(Msg.assistant(new ToolUseBlock(id, name, args)), null, "tool_calls");
    }

    private static String output(Msg message) {
        var result = message.getContentBlocks(ToolResultBlock.class).getFirst();
        assertFalse(result.isError(), result::getOutput);
        return result.getOutput();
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
