package cn.m4gic7.core.agent;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.core.message.Msg;
import cn.m4gic7.core.message.ToolUseBlock;
import cn.m4gic7.core.state.AgentState;
import cn.m4gic7.core.state.InMemoryAgentStateStore;
import cn.m4gic7.core.tool.ToolContext;
import cn.m4gic7.core.tool.Toolkit;
import cn.m4gic7.core.tool.annotation.Tool;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RuntimeContextTest {
    @Test
    void loadsOnlyExplicitlySavedHistoryForTheSameUserAndSession() {
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        RuntimeContext context = new RuntimeContext("alice", "orders");
        AgentState state = context.loadOrCreateState(store);
        state.addMessage(Msg.user("查询订单"));
        assertTrue(store.load("alice", "orders").isEmpty());
        store.save(state);

        RuntimeContext next = new RuntimeContext("alice", "orders");
        assertEquals(List.of(Msg.user("查询订单")), next.loadOrCreateState(store).getContext());
        assertTrue(new RuntimeContext("bob", "orders").loadOrCreateState(store).getContext().isEmpty());
        assertTrue(new RuntimeContext("alice", "other").loadOrCreateState(store).getContext().isEmpty());
    }

    @Test
    void annotatedToolReceivesTheSameIdentityAsState() throws InterruptedException {
        RuntimeContext context = new RuntimeContext("alice", "orders");
        AgentState state = context.loadOrCreateState(new InMemoryAgentStateStore());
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
