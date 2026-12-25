package cn.m4gic7.miniagent.core.model;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.TextBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChatModelTest {
    @Test
    void plainChatUsesModelDefaults() {
        ChatModel fake = request -> {
            assertTrue(request.getTools().isEmpty());
            assertEquals(new GenerateOptions(null, null, null), request.getOptions());
            return new ChatResponse(Msg.assistant("你好！"), null, null);
        };
        ChatResponse response = fake.chat(new ChatRequest(List.of(Msg.user("你好"))));
        assertEquals("你好！", response.getMessage().getTextContent());
        assertNull(response.getUsage());
    }

    @Test
    void preservesToolCallsAndResultsAcrossTurns() {
        Msg user = Msg.user("查一下订单 1 和 2");
        ToolSchema schema = new ToolSchema("queryOrder", "查询订单", Map.of("type", "object"));
        GenerateOptions options = new GenerateOptions(0.0, 512, 0.9);
        ToolUseBlock first = new ToolUseBlock("c1", schema.getName(), Map.of("id", 1));
        ToolUseBlock second = new ToolUseBlock("c2", schema.getName(), Map.of("id", 2));
        Msg reply = Msg.assistant(new TextBlock("正在查询"), first, second);
        ChatModel fake = request -> {
            assertEquals(List.of(schema), request.getTools());
            assertEquals(options, request.getOptions());
            if (request.getMessages().equals(List.of(user))) {
                return new ChatResponse(reply, new TokenUsage(10, 5, 15), "tool_calls");
            }
            assertEquals(List.of(user, reply, Msg.tool(first.success("已发货")),
                    Msg.tool(second.failure("不存在"))), request.getMessages());
            return new ChatResponse(Msg.assistant("订单 1 已发货，订单 2 不存在"), null, "stop");
        };

        ChatRequest request = new ChatRequest(List.of(user), List.of(schema), options);
        ChatResponse response = fake.chat(request);
        assertEquals("tool_calls", response.getFinishReason());
        assertEquals(15, response.getUsage().getTotalTokens());
        List<ToolUseBlock> calls = response.getMessage().getContentBlocks(ToolUseBlock.class);
        assertEquals(List.of(first, second), calls);
        List<Msg> history = List.of(user, response.getMessage(), Msg.tool(calls.get(0).success("已发货")),
                Msg.tool(calls.get(1).failure("不存在")));
        ChatResponse answer = fake.chat(new ChatRequest(history, request.getTools(), options));
        assertEquals("订单 1 已发货，订单 2 不存在", answer.getMessage().getTextContent());
    }

    @Test
    void snapshotsRequestCollections() {
        var parameters = new HashMap<String, Object>();
        parameters.put("type", "object");
        var schema = new ToolSchema("search", "搜索", parameters);
        var tools = new ArrayList<>(List.of(schema));
        var messages = new ArrayList<>(List.of(Msg.user("搜索")));
        var request = new ChatRequest(messages, tools, GenerateOptions.DEFAULT);
        messages.clear();
        tools.clear();
        parameters.clear();
        assertEquals(List.of(Msg.user("搜索")), request.getMessages());
        assertEquals(Map.of("type", "object"), request.getTools().getFirst().getParameters());
        assertThrows(UnsupportedOperationException.class, () -> request.getMessages().clear());
        assertThrows(UnsupportedOperationException.class, () -> request.getTools().clear());
        assertThrows(UnsupportedOperationException.class, () -> schema.getParameters().clear());
    }

    @Test
    void rejectsInvalidMessagesAndToolNames() {
        assertThrows(IllegalArgumentException.class, () -> new ChatRequest(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ChatResponse(Msg.user("你好"), null, null));
        assertThrows(IllegalArgumentException.class, () -> new ToolSchema(" ", "搜索", Map.of()));
    }

    @Test
    void rejectsInvalidGenerationSettingsAndUsage() {
        assertThrows(IllegalArgumentException.class, () -> new GenerateOptions(Double.NaN, null, null));
        assertThrows(IllegalArgumentException.class, () -> new GenerateOptions(null, 0, null));
        assertThrows(IllegalArgumentException.class, () -> new GenerateOptions(null, null, 1.1));
        assertThrows(IllegalArgumentException.class, () -> new TokenUsage(-1, 0, 0));
    }
}
