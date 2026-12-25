package cn.m4gic7.miniagent.core.tool;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.model.GenerateOptions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;

class ToolkitTest {
    @Test
    void dispatchesModelCallAndReturnsJsonToNextTurn() throws InterruptedException {
        Toolkit toolkit = new Toolkit();
        ToolSchema schema = new ToolSchema("queryOrder", "查询订单状态", Map.of(
                "type", "object", "properties", Map.of("id", Map.of("type", "integer")),
                "required", List.of("id")));
        toolkit.register(new Tool<Map<String, String>>() {
            @Override
            public ToolSchema schema() {
                return schema;
            }

            @Override
            public Map<String, String> execute(Map<String, Object> input, ToolContext context) {
                assertEquals(123, input.get("id"));
                assertEquals("user-1", context.getUserId());
                assertEquals("session-1", context.getSessionId());
                return Map.of("status", "已发货");
            }
        });

        Msg user = Msg.user("查看订单 123");
        ChatModel fake = request -> {
            assertEquals(List.of(schema), request.getTools());
            if (request.getMessages().size() == 1) {
                ToolUseBlock call = new ToolUseBlock("c1", "queryOrder", Map.of("id", 123));
                return new ChatResponse(Msg.assistant(call), null, "tool_calls");
            }
            assertEquals(Msg.tool(new ToolResultBlock("c1", "queryOrder", "{\"status\":\"已发货\"}", false)),
                    request.getMessages().getLast());
            return new ChatResponse(Msg.assistant("订单 123 已发货"), null, "stop");
        };
        ChatRequest request = new ChatRequest(List.of(user), toolkit.getSchemas(), GenerateOptions.DEFAULT);
        Msg reply = fake.chat(request).getMessage();
        ToolUseBlock call = reply.getContentBlocks(ToolUseBlock.class).getFirst();
        ToolResultBlock result = toolkit.execute(call, new ToolContext("user-1", "session-1"));
        ChatRequest next = new ChatRequest(List.of(user, reply, Msg.tool(result)),
                toolkit.getSchemas(), GenerateOptions.DEFAULT);
        assertEquals("订单 123 已发货", fake.chat(next).getMessage().getTextContent());
    }

    @Test
    void preservesRegistrationOrderAndOriginalImplementation() throws InterruptedException {
        Toolkit toolkit = new Toolkit();
        Tool<String> first = tool("text", () -> "原文");
        toolkit.register(first);
        List<ToolSchema> snapshot = toolkit.getSchemas();
        Tool<Object> second = tool("empty", () -> null);
        toolkit.register(second);
        assertEquals(List.of(first.schema()), snapshot);
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        assertEquals(List.of(first.schema(), second.schema()), toolkit.getSchemas());
        assertThrows(IllegalArgumentException.class, () -> toolkit.register(tool("text", () -> "替换")));
        ToolUseBlock call = new ToolUseBlock("a", "text", Map.of());
        assertEquals(call.success("原文"), toolkit.execute(call));
        assertEquals("null", toolkit.execute(new ToolUseBlock("b", "empty", Map.of())).getOutput());
    }

    @Test
    void reportsFailuresWithoutLeakingExceptions() throws InterruptedException {
        Toolkit toolkit = new Toolkit();
        ToolUseBlock call = new ToolUseBlock("c", "lookup", Map.of());
        assertEquals(call.failure("未注册的工具：lookup"), toolkit.execute(call));
        toolkit.register(tool("lookup", () -> { throw new Exception("内部信息"); }));
        assertEquals(call.failure("工具执行失败"), toolkit.execute(call));
        toolkit.register(tool("invalid", Object::new));
        ToolResultBlock result = toolkit.execute(new ToolUseBlock("d", "invalid", Map.of()));
        assertTrue(result.isError());
        assertTrue(result.getOutput().contains("JSON"));
    }

    @Test
    void propagatesInterruptionAndCancellation() {
        Toolkit toolkit = new Toolkit();
        toolkit.register(tool("interrupt", () -> { throw new InterruptedException(); }));
        toolkit.register(tool("cancel", () -> { throw new CancellationException(); }));
        assertThrows(InterruptedException.class,
                () -> toolkit.execute(new ToolUseBlock("a", "interrupt", Map.of())));
        assertThrows(CancellationException.class,
                () -> toolkit.execute(new ToolUseBlock("b", "cancel", Map.of())));
    }

    private static <T> Tool<T> tool(String name, Callable<T> action) {
        return new Tool<>() {
            @Override
            public ToolSchema schema() {
                return new ToolSchema(name, "测试工具", Map.of());
            }

            @Override
            public T execute(Map<String, Object> input, ToolContext context) throws Exception {
                assertSame(ToolContext.EMPTY, context);
                return action.call();
            }
        };
    }
}
