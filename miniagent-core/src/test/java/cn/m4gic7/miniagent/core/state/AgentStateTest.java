package cn.m4gic7.miniagent.core.state;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AgentStateTest {
    @Test
    void loadOrCreateRestoresOnlyExplicitlySavedHistoryForTheSameUserAndSession() {
        AgentStateStore store = new InMemoryAgentStateStore();
        AgentState state = store.loadOrCreate("alice", "orders");
        state.addMessage(Msg.user("查询订单"));
        assertTrue(store.load("alice", "orders").isEmpty());
        store.save(state);

        assertEquals(List.of(Msg.user("查询订单")), store.loadOrCreate("alice", "orders").getContext());
        assertTrue(store.loadOrCreate("bob", "orders").getContext().isEmpty());
        assertTrue(store.loadOrCreate("alice", "other").getContext().isEmpty());
    }

    @Test
    void restoresOrderedToolHistoryForNextRequest() {
        AgentStateStore store = new InMemoryAgentStateStore();
        AgentState state = new AgentState("alice", "orders");
        ToolUseBlock call = new ToolUseBlock("c1", "queryOrder", Map.of("id", 123));
        List<Msg> history = List.of(Msg.user("查订单 123"), Msg.assistant(call),
                Msg.tool(call.success("已发货，单号 SF001")), Msg.assistant("已发货"));
        history.forEach(state::addMessage);
        store.save(state);

        AgentState next = store.load("alice", "orders").orElseThrow();
        Msg question = Msg.user("单号是多少？");
        next.addMessage(question);
        ChatRequest request = new ChatRequest(next.getContext());
        assertEquals(history, request.getMessages().subList(0, history.size()));
        assertEquals(question, request.getMessages().getLast());
    }

    @Test
    void onlyExplicitSaveReplacesHistory() {
        AgentStateStore store = new InMemoryAgentStateStore();
        AgentState state = new AgentState("u", "s");
        state.addMessage(Msg.user("你好"));
        List<Msg> snapshot = state.getContext();
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        store.save(state);
        state.clear();
        assertEquals(List.of(Msg.user("你好")), snapshot);
        AgentState copy = store.load("u", "s").orElseThrow();
        assertEquals(snapshot, copy.getContext());
        copy.clear();
        assertEquals(snapshot, store.load("u", "s").orElseThrow().getContext());
        store.save(copy);
        assertTrue(store.load("u", "s").orElseThrow().getContext().isEmpty());
    }

    @Test
    void isolatesUsersSessionsAndKeysContainingSeparators() {
        AgentStateStore store = new InMemoryAgentStateStore();
        assertTrue(store.load("a", "b:c").isEmpty());
        for (AgentState state : List.of(new AgentState("a", "b:c"), new AgentState("a:b", "c"),
                new AgentState("a", "c"), new AgentState("b", "b:c"))) {
            state.addMessage(Msg.user(state.getUserId() + "/" + state.getSessionId()));
            store.save(state);
        }
        store.delete("a", "b:c");
        store.delete("a", "b:c");
        assertTrue(store.load("a", "b:c").isEmpty());
        assertEquals(List.of(Msg.user("a:b/c")), store.load("a:b", "c").orElseThrow().getContext());
        assertEquals(List.of(Msg.user("a/c")), store.load("a", "c").orElseThrow().getContext());
        assertEquals(List.of(Msg.user("b/b:c")), store.load("b", "b:c").orElseThrow().getContext());
    }

    @Test
    void rejectsInvalidIdentifiersAndNullMessages() {
        AgentStateStore store = new InMemoryAgentStateStore();
        assertThrows(IllegalArgumentException.class, () -> new AgentState(" ", "s"));
        assertThrows(IllegalArgumentException.class, () -> new AgentState("u", null));
        assertThrows(IllegalArgumentException.class, () -> store.load(null, "s"));
        assertThrows(IllegalArgumentException.class, () -> store.delete("u", ""));
        assertThrows(NullPointerException.class, () -> new AgentState("u", "s").addMessage(null));
    }
}
