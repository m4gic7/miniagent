package cn.m4gic7.miniagent.core.agent;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.event.AgentEventType;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.middleware.Middleware;
import cn.m4gic7.miniagent.core.middleware.ModelHandler;
import cn.m4gic7.miniagent.core.middleware.ToolHandler;
import cn.m4gic7.miniagent.core.state.InMemoryAgentStateStore;
import cn.m4gic7.miniagent.core.tool.ToolContext;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ReActAgentTest {
    @Test
    void executesMultipleToolsThenAnotherRoundAndRestoresHistory() throws Exception {
        Toolkit toolkit = new Toolkit();
        AtomicInteger executions = new AtomicInteger();
        toolkit.registerTool(new Object() {
            @Tool public String lookup(@ToolParam(name = "id") Long id, ToolContext context) {
                assertEquals("alice", context.getUserId());
                executions.incrementAndGet();
                return "SF" + id;
            }
        });
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        AtomicInteger rounds = new AtomicInteger();
        Agent agent = ReActAgent.builder().systemPrompt("订单助手").toolkit(toolkit).stateStore(store)
                .model(request -> {
                    assertEquals(Msg.system("订单助手"), request.getMessages().getFirst());
                    assertEquals(1, request.getTools().size());
                    int round = rounds.incrementAndGet();
                    if (round == 1) return reply(Msg.assistant(
                            new ToolUseBlock("a", "lookup", Map.of("id", 1)),
                            new ToolUseBlock("b", "lookup", Map.of("id", 2))));
                    if (round == 2) {
                        assertEquals(5, request.getMessages().size());
                        return reply(Msg.assistant(new ToolUseBlock("c", "lookup", Map.of("id", 3))));
                    }
                    if (round == 4) assertEquals(Msg.user("继续追问"), request.getMessages().getLast());
                    return reply(Msg.assistant("已查询"));
                }).build();
        RuntimeContext context = new RuntimeContext("alice", "orders");
        assertEquals(Msg.assistant("已查询"), agent.callBlocking(Msg.user("查订单"), context));
        assertEquals(3, executions.get());
        assertEquals(7, store.load("alice", "orders").orElseThrow().getContext().size());
        agent.callBlocking(Msg.user("继续追问"), new RuntimeContext("alice", "orders"));
        assertEquals(9, store.load("alice", "orders").orElseThrow().getContext().size());
        assertTrue(store.load("alice", "orders").orElseThrow().getContext().stream()
                .noneMatch(msg -> msg.equals(Msg.system("订单助手"))));
    }

    @Test
    void feedsUnknownToolFailureBackToModel() throws Exception {
        AtomicInteger rounds = new AtomicInteger();
        Agent agent = ReActAgent.builder().model(request -> {
            if (rounds.incrementAndGet() == 1) {
                return reply(Msg.assistant(new ToolUseBlock("x", "missing", Map.of())));
            }
            assertTrue(request.getMessages().getLast().getContentBlocks(
                    cn.m4gic7.miniagent.core.message.ToolResultBlock.class).getFirst().isError());
            return reply(Msg.assistant("暂时无法查询"));
        }).build();
        assertEquals(Msg.assistant("暂时无法查询"),
                agent.callBlocking(Msg.user("查询"), new RuntimeContext("u", "s")));
    }

    @Test
    void exhaustedBudgetDoesNotExecuteLastRoundToolsOrSavePartialHistory() {
        Toolkit toolkit = new Toolkit();
        AtomicInteger executions = new AtomicInteger();
        toolkit.registerTool(new Object() {
            @Tool public int change() { return executions.incrementAndGet(); }
        });
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        Agent agent = ReActAgent.builder().maxIterations(1).stateStore(store).toolkit(toolkit)
                .model(request -> reply(Msg.assistant(new ToolUseBlock("c", "change", Map.of())))).build();
        assertThrows(IllegalStateException.class,
                () -> agent.callBlocking(Msg.user("修改"), new RuntimeContext("u", "s")));
        assertEquals(0, executions.get());
        assertTrue(store.load("u", "s").isEmpty());
    }

    @Test
    void modelFailurePreservesPreviousCompletedTurn() throws Exception {
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        RuntimeContext context = new RuntimeContext("u", "s");
        ReActAgent.builder().stateStore(store).model(request -> reply(Msg.assistant("你好")))
                .build().callBlocking(Msg.user("hello"), context);
        Agent failing = ReActAgent.builder().stateStore(store).model(request -> {
            throw new IllegalStateException("服务不可用");
        }).build();
        assertThrows(IllegalStateException.class, () -> failing.callBlocking(Msg.user("新问题"), context));
        assertEquals(List.of(Msg.user("hello"), Msg.assistant("你好")),
                store.load("u", "s").orElseThrow().getContext());
    }

    @Test
    void interruptionPropagatesWithoutSavingIncompleteToolPairs() {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new Object() {
            @Tool public String stop() throws InterruptedException { throw new InterruptedException(); }
        });
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        Agent agent = ReActAgent.builder().stateStore(store).toolkit(toolkit)
                .model(request -> reply(Msg.assistant(new ToolUseBlock("c", "stop", Map.of())))).build();
        assertThrows(InterruptedException.class,
                () -> agent.callBlocking(Msg.user("执行"), new RuntimeContext("u", "s")));
        assertTrue(Thread.interrupted()); // callBlocking 还原中断标志，清理测试线程。
        assertTrue(store.load("u", "s").isEmpty());
    }

    @Test
    void rejectsIncompleteResponseInvalidInputAndConfiguration() {
        assertThrows(NullPointerException.class, () -> ReActAgent.builder().build());
        assertThrows(IllegalArgumentException.class, () -> ReActAgent.builder().maxIterations(0));
        RuntimeContext context = new RuntimeContext("u", "s");
        Agent agent = ReActAgent.builder().model(request -> new ChatResponse(Msg.assistant("截断"), null, "length"))
                .build();
        assertThrows(IllegalStateException.class, () -> agent.callBlocking(Msg.user("问题"), context));
        assertThrows(IllegalArgumentException.class, () -> agent.callBlocking(Msg.assistant("非法输入"), context));
        Agent duplicate = ReActAgent.builder().model(request -> reply(Msg.assistant(
                new ToolUseBlock("c", "a", Map.of()), new ToolUseBlock("c", "b", Map.of())))).build();
        assertThrows(IllegalStateException.class, () -> duplicate.callBlocking(Msg.user("执行"), context));
    }

    @Test
    void middlewareHooksWrapModelAndToolCallsInOrder() throws Exception {
        List<String> order = new java.util.ArrayList<>();
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new Object() {
            @Tool public String ping() { return "pong"; }
        });
        Middleware middleware = new Middleware() {
            @Override
            public cn.m4gic7.miniagent.core.model.ChatRequest beforeModel(
                    cn.m4gic7.miniagent.core.model.ChatRequest request, RuntimeContext context) {
                order.add("before");
                return request;
            }

            @Override
            public ChatResponse wrapModelCall(cn.m4gic7.miniagent.core.model.ChatRequest request, ModelHandler next)
                    throws InterruptedException {
                order.add("model-enter");
                ChatResponse response = next.handle(request);
                order.add("model-exit");
                return response;
            }

            @Override
            public ChatResponse afterModel(
                    cn.m4gic7.miniagent.core.model.ChatRequest request, ChatResponse response, RuntimeContext context) {
                order.add("after");
                return response;
            }

            @Override
            public cn.m4gic7.miniagent.core.message.ToolResultBlock wrapToolCall(
                    ToolUseBlock call, ToolContext context, ToolHandler next) throws InterruptedException {
                order.add("tool-enter");
                var result = next.handle(call, context);
                order.add("tool-exit");
                return result;
            }
        };
        AtomicInteger rounds = new AtomicInteger();
        Agent agent = ReActAgent.builder().toolkit(toolkit).middleware(middleware).model(request -> {
            if (rounds.incrementAndGet() == 1) {
                return reply(Msg.assistant(new ToolUseBlock("t", "ping", Map.of())));
            }
            return reply(Msg.assistant("done"));
        }).build();

        assertEquals(Msg.assistant("done"), agent.callBlocking(Msg.user("go"), new RuntimeContext("u", "s")));
        assertEquals(List.of(
                "before", "model-enter", "model-exit", "after",
                "tool-enter", "tool-exit",
                "before", "model-enter", "model-exit", "after"), order);
    }

    @Test
    void reactorEventStreamIsLazyStreamsProgressAndReturnsSameFinalResult() throws Exception {
        AtomicInteger modelCalls = new AtomicInteger();
        ReActAgent agent = ReActAgent.builder().model(request -> {
            modelCalls.incrementAndGet();
            return reply(Msg.assistant("done"));
        }).build();
        RuntimeContext context = new RuntimeContext("u", "s");
        var events = agent.streamEvents(Msg.user("go"), context);
        assertEquals(0, modelCalls.get());
        List<AgentEventType> seen = new java.util.ArrayList<>();
        Msg result = agent.call(Msg.user("go"), new RuntimeContext("u", "mono"))
                .doOnSubscribe(ignored -> assertEquals(0, modelCalls.get()))
                .block();
        assertEquals(Msg.assistant("done"), result);
        assertEquals(1, modelCalls.get());
        assertEquals(Msg.assistant("done"),
                events.filter(e -> e.getType() == AgentEventType.AGENT_RESULT)
                        .map(e -> e.getResult()).blockLast());
        events = agent.streamEvents(Msg.user("go"), new RuntimeContext("u", "flux"));
        events.doOnNext(e -> seen.add(e.getType())).blockLast();
        assertEquals(List.of(AgentEventType.AGENT_START, AgentEventType.MODEL_CALL_START,
                AgentEventType.MODEL_CALL_END, AgentEventType.AGENT_RESULT, AgentEventType.AGENT_END), seen);
    }

    @Test
    void cancellingAtToolStartDoesNotExecuteToolOrSaveHistory() {
        Toolkit toolkit = new Toolkit();
        AtomicInteger toolCalls = new AtomicInteger();
        toolkit.registerTool(new Object() {
            @Tool public int ping() { return toolCalls.incrementAndGet(); }
        });
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        Agent agent = ReActAgent.builder().toolkit(toolkit).stateStore(store)
                .model(request -> reply(Msg.assistant(new ToolUseBlock("t", "ping", Map.of()))))
                .build();

        var last = agent.streamEvents(Msg.user("go"), new RuntimeContext("u", "s"))
                .takeUntil(event -> event.getType() == AgentEventType.TOOL_CALL_START)
                .blockLast();

        assertNotNull(last);
        assertEquals(AgentEventType.TOOL_CALL_START, last.getType());
        assertEquals(0, toolCalls.get());
        assertTrue(store.load("u", "s").isEmpty());
    }

    private static ChatResponse reply(Msg message) {
        return new ChatResponse(message, null, null);
    }
}
