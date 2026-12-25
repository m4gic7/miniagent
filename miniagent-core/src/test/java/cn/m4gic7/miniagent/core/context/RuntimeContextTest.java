package cn.m4gic7.miniagent.core.context;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.state.AgentState;
import cn.m4gic7.miniagent.core.state.InMemoryAgentStateStore;
import cn.m4gic7.miniagent.core.tool.ToolContext;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RuntimeContextTest {
    @Test
    void annotatedToolReceivesTheSameIdentityAsState() throws InterruptedException {
        RuntimeContext context = new RuntimeContext("alice", "orders");
        AgentState state = new InMemoryAgentStateStore().loadOrCreate(context.getUserId(), context.getSessionId());
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new Object() {
            @Tool
            public String identity(ToolContext injected) {
                assertSame(context.getToolContext(), injected);
                return injected.getUserId() + "/" + injected.getSessionId();
            }
        });
        ToolUseBlock call = new ToolUseBlock("c1", "identity", Map.of());
        assertEquals(call.success(state.getUserId() + "/" + state.getSessionId()),
                toolkit.execute(call, context.getToolContext()));
    }

    @Test
    void rejectsMissingIdentity() {
        assertThrows(IllegalArgumentException.class, () -> new RuntimeContext(null, "s"));
        assertThrows(IllegalArgumentException.class, () -> new RuntimeContext(" ", "s"));
        assertThrows(IllegalArgumentException.class, () -> new RuntimeContext("u", null));
        assertThrows(IllegalArgumentException.class, () -> new RuntimeContext("u", " "));
    }
}
