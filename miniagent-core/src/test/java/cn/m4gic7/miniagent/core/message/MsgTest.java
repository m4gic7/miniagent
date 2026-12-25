package cn.m4gic7.miniagent.core.message;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MsgTest {
    @Test
    void plainConversation() {
        Msg system = Msg.system("你是助手");
        Msg user = Msg.user("你好");
        Msg assistant = Msg.assistant("你好！");
        assertEquals(MsgRole.SYSTEM, system.getRole());
        assertEquals(MsgRole.USER, user.getRole());
        assertEquals(MsgRole.ASSISTANT, assistant.getRole());
        assertEquals("你是助手", system.getTextContent());
        assertEquals("你好", user.getTextContent());
        assertEquals("你好！", assistant.getTextContent());
    }

    @Test
    void matchesOutOfOrderResultsForTheSameTool() {
        ToolUseBlock first = new ToolUseBlock("c1", "queryOrder", Map.of("id", 1));
        ToolUseBlock second = new ToolUseBlock("c2", "queryOrder", Map.of("id", 2));
        Msg reply = Msg.assistant(new TextBlock("开始查询"), first, new TextBlock("再查一单"), second);
        assertEquals("开始查询\n再查一单", reply.getTextContent());
        assertEquals(List.of(first, second), reply.getContentBlocks(ToolUseBlock.class));

        Msg error = Msg.tool(second.failure("订单不存在"));
        Msg ok = Msg.tool(first.success("已发货"));
        assertEquals(MsgRole.TOOL, error.getRole());
        assertEquals(List.of(new ToolResultBlock("c2", "queryOrder", "订单不存在", true)), error.getContent());
        assertEquals(List.of(new ToolResultBlock("c1", "queryOrder", "已发货", false)), ok.getContent());
        assertEquals("", ok.getTextContent());
    }

    @Test
    void snapshotsBlocksAndTopLevelArguments() {
        Map<String, Object> input = new HashMap<String, Object>();
        input.put("filter", null);
        ToolUseBlock call = new ToolUseBlock("c1", "search", input);
        List<ContentBlock> blocks = new ArrayList<ContentBlock>();
        blocks.add(call);
        Msg msg = new Msg(MsgRole.ASSISTANT, "researcher", blocks);
        input.clear();
        blocks.clear();
        assertEquals("researcher", msg.getName());
        assertEquals(List.of(call), msg.getContent());
        assertTrue(call.getInput().containsKey("filter"));
        try {
            msg.getContent().clear();
            fail("Expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // 符合预期
        }
        try {
            call.getInput().clear();
            fail("Expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // 符合预期
        }
    }

    @Test
    void rejectsInvalidMessages() {
        ToolUseBlock call = new ToolUseBlock("c1", "search", Map.of());
        try {
            new ToolUseBlock(" ", "search", Map.of());
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 符合预期
        }
        try {
            Msg.assistant();
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 符合预期
        }
        try {
            new Msg(MsgRole.USER, "user", List.of(call));
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 符合预期
        }
        try {
            Msg.assistant(call.success("ok"));
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 符合预期
        }
        try {
            new Msg(MsgRole.TOOL, "search", List.of(call));
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // 符合预期
        }
    }
}
