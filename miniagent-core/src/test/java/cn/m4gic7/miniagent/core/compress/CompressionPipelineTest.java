package cn.m4gic7.miniagent.core.compress;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.compress.strategy.SlidingWindowCompressor;
import cn.m4gic7.miniagent.core.compress.strategy.SummaryCompressor;
import cn.m4gic7.miniagent.core.compress.strategy.ToolResultPruneCompressor;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.model.GenerateOptions;
import cn.m4gic7.miniagent.core.state.InMemoryAgentStateStore;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CompressionPipelineTest {
    /** 模型未声明窗口时也启用预算检查；关闭后不再拦截超长的当前轮。 */
    @Test
    void unknownWindowUsesFallbackUnlessDisabled() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        ReActAgent.Builder builder = ReActAgent.builder().model(request -> {
            calls.incrementAndGet();
            return new ChatResponse(Msg.assistant("ok"), null, "stop");
        });
        RuntimeContext context = new RuntimeContext("u", "fallback");
        Msg input = Msg.user(text(128_000, '中'));
        assertThrows(IllegalStateException.class, () -> builder.build().callBlocking(input, context));
        assertEquals(0, calls.get());
        assertEquals(Msg.assistant("ok"), builder.disableCompression().build().callBlocking(input, context));
        assertEquals(1, calls.get());
    }

    private static String text(int length, char value) {
        char[] chars = new char[length];
        Arrays.fill(chars, value);
        return new String(chars);
    }

    /** 用文本长度代替真实分词，便于精确验证预算边界。 */
    private static CompressionPipeline.Builder pipeline() {
        return CompressionPipeline.builder().contextWindow(100)
                .tokenCounter(r -> r.getMessages().stream().mapToInt(m -> m.getTextContent().length()).sum());
    }

    /** 跳过不适用或扩大请求的算法，达到目标后不再执行。 */
    @Test
    void stagesUseBestCandidateAndStopAtTarget() throws Exception {
        CompressionPipeline chain = pipeline().addIf(c -> false, c -> fail())
                .add(c -> Arrays.asList(Msg.assistant(text(100, 'x'))))
                .add(c -> {
                    assertEquals(85, c.currentTokens());
                    assertEquals(35, c.excessTokens());
                    return Arrays.asList(Msg.assistant(text(60, 'a')));
                }).add(c -> {
                    assertEquals(65, c.currentTokens());
                    assertEquals(1, c.history().size());
                    return Arrays.asList(Msg.assistant(text(45, 'b')));
                }).add(c -> fail()).build();
        ChatRequest small = new ChatRequest(Arrays.asList(Msg.user(text(79, 'x'))));
        assertSame(small, chain.compress(small));
        ChatRequest request = new ChatRequest(Arrays.asList(Msg.system("sys"), Msg.user(text(80, 'x')), Msg.user("ok")));
        assertEquals(Arrays.asList(Msg.system("sys"), Msg.assistant(text(45, 'b')), Msg.user("ok")),
                chain.compress(request).getMessages());
    }

    /** 预留输出空间可能提前触发压缩，软目标不作为拒绝请求的依据。 */
    @Test
    void reserveForcesEarlyCompressionAndSoftTargetIsNotHardLimit() throws Exception {
        CompressionPipeline chain = pipeline().reservedTokens(20).add(c -> Arrays.asList(Msg.assistant(text(55, 'x')))).build();
        GenerateOptions options = new GenerateOptions(null, 30, null);
        ChatRequest request = new ChatRequest(Arrays.asList(Msg.user(text(70, 'a')), Msg.user("b")), Arrays.asList(), options);
        assertSame(options, chain.compress(request).getOptions());
        assertEquals(55, chain.compress(request).getMessages().get(0).getTextContent().length());
        assertThrows(IllegalStateException.class, () -> chain.compress(new ChatRequest(Arrays.asList(Msg.user(text(81, 'a'))))));
    }

    /** 逐项核对文本、参数和结果，避免正文在消息和内容块上重复计数。 */
    @Test
    void countsContentExactlyOnce() {
        TokenCounter.Additive counter = TokenCounter.estimated();
        assertEquals(2, counter.countText("中文"));
        assertEquals(2, counter.countText("abcd"));
        assertEquals(15, counter.countMessage(Msg.user("abc")));
        ToolUseBlock call = new ToolUseBlock("id", "run", Collections.singletonMap("x", 1));
        assertEquals(12 + 3 + 12 + 1 + 1 + 3, counter.countMessage(Msg.assistant(call)));
        assertEquals(12 + 1 + 12 + 1 + 1 + 2, counter.countMessage(Msg.tool(call.success("中文"))));
    }

    /** 多次试算复用系统提示、当前轮和工具定义，仅首尾两次统计完整请求。 */
    @Test
    void reusesFixedBudgetAcrossWindowProbes() throws Exception {
        AtomicInteger toolCounts = new AtomicInteger();
        TokenCounter.Additive counter = new TokenCounter.Additive() {
            public int countText(String text) { return text.length(); }
            public int countMessage(Msg msg) { return countText(msg.getTextContent()); }
            public int countTools(List<ToolSchema> tools) {
                toolCounts.incrementAndGet();
                return tools.size() * 10;
            }
        };
        ToolSchema tool = new ToolSchema("run", "test", Collections.emptyMap());
        Msg recent = Msg.user(text(30, 'a'));
        ChatRequest request = new ChatRequest(Arrays.asList(Msg.system("12345"), Msg.user(text(50, 'x')),
                Msg.user("b"), recent, Msg.user("12345")), Collections.singletonList(tool), GenerateOptions.DEFAULT);
        CompressionPipeline chain = CompressionPipeline.builder().contextWindow(100).tokenCounter(counter)
                .add(ctx -> {
                    assertEquals(20, ctx.countTokens(Collections.emptyList()));
                    assertEquals(50, ctx.countTokens(Collections.singletonList(recent)));
                    return ctx.history();
                }).add(new SlidingWindowCompressor()).build();
        assertEquals(Arrays.asList(Msg.system("12345"), recent, Msg.user("12345")), chain.compress(request).getMessages());
        assertEquals(2, toolCounts.get());
    }

    /** 自定义整包计数器可以有非线性开销，不能拆成消息计数之和。 */
    @Test
    void customCounterSeesWholeRequestDuringProbes() throws Exception {
        CompressionPipeline chain = CompressionPipeline.builder().contextWindow(100)
                .tokenCounter(request -> request.getMessages().size() * request.getMessages().size() * 10)
                .add(ctx -> {
                    assertEquals(40, ctx.countTokens(Collections.emptyList()));
                    return Collections.emptyList();
                }).build();
        ChatRequest request = new ChatRequest(Arrays.asList(Msg.system("sys"), Msg.user("old"), Msg.user("new")));
        assertEquals(Arrays.asList(Msg.system("sys"), Msg.user("new")), chain.compress(request).getMessages());
    }

    /** 验证工具清理后的内容传给摘要模型，原请求保持不变。 */
    @Test
    void pruneThenSummarizeWithoutChangingToolIdsOrRequestMetadata() throws Exception {
        ToolUseBlock call = new ToolUseBlock("id", "lookup", Collections.singletonMap("key", "test"));
        Msg result = Msg.tool(call.failure(text(2000, 'x')));
        ToolSchema schema = new ToolSchema("lookup", "search", Collections.emptyMap());
        ChatRequest request = new ChatRequest(Arrays.asList(Msg.user("old"), Msg.assistant(call), result,
                Msg.assistant("done"), Msg.user("new")), Arrays.asList(schema), GenerateOptions.DEFAULT);
        CompressionPipeline chain = CompressionPipeline.builder().contextWindow(500).targetRatio(0.30)
                .add(new ToolResultPruneCompressor())
                .add(new SummaryCompressor(r -> {
                    assertTrue(r.getTools().isEmpty());
                    ToolResultBlock pruned = r.getMessages().get(3).getContentBlocks(ToolResultBlock.class).get(0);
                    assertTrue(pruned.isError());
                    assertEquals("id", pruned.getCallId());
                    assertTrue(pruned.getOutput().length() < 2000);
                    return new ChatResponse(Msg.assistant("short"), null, "stop");
                })).build();
        ChatRequest output = chain.compress(request);
        assertEquals(Arrays.asList(schema), output.getTools());
        assertEquals(Arrays.asList(Msg.assistant("[历史摘要]\nshort"), Msg.user("new")), output.getMessages());
        assertSame(result, request.getMessages().get(2));
        assertTrue(TokenCounter.estimated().count(output) > TokenCounter.estimated().count(new ChatRequest(output.getMessages())));
    }

    /** 摘要被截断时继续滑窗，保留当前批次和完整的历史轮次。 */
    @Test
    void windowKeepsWholeTurnsAndCurrentToolBatchEvenAfterTruncatedSummary() throws Exception {
        ToolUseBlock call = new ToolUseBlock("a", "lookup", Collections.emptyMap());
        List<Msg> messages = Arrays.asList(Msg.system("sys"), Msg.user("old"), Msg.assistant(text(90, 'x')),
                Msg.user("recent"), Msg.assistant(call), Msg.tool(call.success("ok")), Msg.assistant("done"),
                Msg.user("current"), Msg.assistant(call), Msg.tool(call.success("answer")));
        CompressionPipeline chain = pipeline().add(new SummaryCompressor(r -> new ChatResponse(Msg.assistant("bad"), null, "length")))
                .add(new SlidingWindowCompressor()).build();
        List<Msg> output = chain.compress(new ChatRequest(messages)).getMessages();
        assertEquals(Msg.system("sys"), output.get(0));
        assertEquals(messages.subList(3, messages.size()), output.subList(1, output.size()));
        CompressionPipeline broken = pipeline().add(c -> Arrays.asList(Msg.assistant(call))).build();
        assertThrows(IllegalArgumentException.class, () -> broken.compress(new ChatRequest(messages)));
    }

    /** 普通和流式调用共用压缩入口；超限时不调用主模型、不保存半轮消息。 */
    @Test
    void agentCompressesEachRequestButSavesOriginalConversation() throws Exception {
        InMemoryAgentStateStore store = new InMemoryAgentStateStore();
        RuntimeContext ctx = new RuntimeContext("u", "s");
        AtomicInteger calls = new AtomicInteger();
        ReActAgent agent = ReActAgent.builder().stateStore(store).systemPrompt("sys")
                .compression(pipeline().add(new SlidingWindowCompressor()).build())
                .model(request -> {
                    int i = calls.incrementAndGet();
                    if (i == 2) {
                        assertEquals(Arrays.asList(Msg.system("sys"), Msg.user("new")), request.getMessages());
                        return new ChatResponse(Msg.assistant(new ToolUseBlock("a", "missing", Collections.emptyMap())), null, "tool_calls");
                    }
                    if (i == 3) {
                        assertEquals(4, request.getMessages().size());
                        assertEquals(Msg.user("new"), request.getMessages().get(1));
                    }
                    return new ChatResponse(Msg.assistant("ok"), null, "stop");
                }).build();
        Msg original = Msg.user(text(85, 'x'));
        agent.callBlocking(original, ctx);
        agent.streamEvents(Msg.user("new"), ctx).blockLast();
        List<Msg> history = store.load("u", "s").orElseThrow(() -> new AssertionError("会话历史未保存")).getContext();
        assertEquals(original, history.get(0));
        assertEquals(6, history.size());
        assertThrows(IllegalStateException.class, () -> agent.callBlocking(Msg.user(text(101, 'x')), ctx));
        assertEquals(3, calls.get());
        assertEquals(history, store.load("u", "s").orElseThrow(() -> new AssertionError("会话历史未保存")).getContext());
    }
}
