package cn.m4gic7.miniagent.core.agent;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.compress.CompressionPipeline;
import cn.m4gic7.miniagent.core.event.AgentEvent;
import cn.m4gic7.miniagent.core.event.AgentEventType;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.model.GenerateOptions;
import cn.m4gic7.miniagent.core.middleware.Middleware;
import cn.m4gic7.miniagent.core.middleware.ModelHandler;
import cn.m4gic7.miniagent.core.middleware.ToolHandler;
import cn.m4gic7.miniagent.core.state.AgentState;
import cn.m4gic7.miniagent.core.state.AgentStateStore;
import cn.m4gic7.miniagent.core.state.InMemoryAgentStateStore;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 同步推理循环：模型提出工具请求，按顺序执行并反馈结果，直到模型给出最终回答。 */
public final class ReActAgent implements Agent {
    /** 智能体显示名，仅用于标识实例，不参与会话隔离。 */
    private final String name;
    /** 每次推理放在消息开头的系统指令；未配置时为 null，不写入会话历史。 */
    private final Msg systemMessage;
    /** 负责单次推理的模型。 */
    private final ChatModel model;
    /** 提供工具定义，并按名称执行模型请求的工具。 */
    private final Toolkit toolkit;
    /** 跨调用保存已完成的对话，按用户和会话隔离。 */
    private final AgentStateStore stateStore;
    /** 每次模型请求使用的生成参数。 */
    private final GenerateOptions options;
    /** 一次调用允许的模型推理总次数，包含生成最终回答的那一次。 */
    private final int maxIterations;
    /** 按注册顺序执行的中间件链。 */
    private final List<Middleware> middlewares;
    /** 可选的请求压缩管道，所有会话共享配置，不共享压缩结果。 */
    private final CompressionPipeline compression;

    private ReActAgent(Builder builder) {
        name = builder.name;
        systemMessage = builder.systemPrompt == null ? null : Msg.system(builder.systemPrompt);
        model = Objects.requireNonNull(builder.model, "model");
        toolkit = builder.toolkit == null ? new Toolkit() : builder.toolkit;
        stateStore = builder.stateStore == null ? new InMemoryAgentStateStore() : builder.stateStore;
        options = builder.options;
        maxIterations = builder.maxIterations;
        middlewares = List.copyOf(builder.middlewares);
        // 每次构建都按当前模型选择默认窗口，避免复用构建器时沿用旧模型预算。
        compression = builder.compressionDisabled || builder.compression != null
                ? builder.compression : CompressionPipeline.defaults(model.getContextWindowSize());
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getName() {
        return name;
    }

    /**
     * 仅在获得最终回答后保存整轮历史。失败或中断不保存工作副本，但无法撤销已执行工具的外部操作。
     * 推理次数耗尽、回复截断或工具调用编号冲突时抛出 IllegalStateException。
     */
    @Override
    public Mono<Msg> call(Msg input, RuntimeContext context) {
        // 普通调用从同一事件流取最终结果，不维护另一套推理循环。
        return streamEvents(input, context)
                .filter(event -> event.getType() == AgentEventType.AGENT_RESULT)
                .map(AgentEvent::getResult)
                .single();
    }

    /** 订阅时执行；当前 ChatModel 和工具本身仍是同步实现，会占用订阅线程。 */
    @Override
    public Flux<AgentEvent> streamEvents(Msg input, RuntimeContext context) {
        return Flux.create(sink -> {
            // 每次订阅生成独立执行 ID；它只关联本次事件，不作为会话存储键。
            String runId = UUID.randomUUID().toString();
            long start = System.nanoTime();
            if (sink.isCancelled()) return;
            sink.next(AgentEvent.agentStart(runId));
            try {
                Msg reply = run(input, context, event -> {
                    if (!sink.isCancelled()) sink.next(event);
                }, runId, sink::isCancelled);
                if (sink.isCancelled()) return;
                sink.next(AgentEvent.agentResult(runId, reply));
                sink.next(AgentEvent.agentEnd(runId, elapsedSince(start)));
                sink.complete();
            } catch (InterruptedException | RuntimeException failure) {
                if (sink.isCancelled()) return;
                sink.next(AgentEvent.agentError(runId, elapsedSince(start), failure.getClass().getName()));
                sink.error(failure);
            }
        });
    }

    private Msg run(Msg input, RuntimeContext context,
            Consumer<AgentEvent> eventConsumer, String runId,
            BooleanSupplier cancelled)
            throws InterruptedException {
        checkCancelled(cancelled);
        if (input.getRole() != MsgRole.USER) {
            throw new IllegalArgumentException("Agent 只接受用户消息");
        }
        AgentState state = stateStore.loadOrCreate(context.getUserId(), context.getSessionId());
        state.addMessage(input);
        // 一次调用复用同一份工具定义快照；包括 load_skill 在内的工具需在调用前注册。
        var schemas = toolkit.getSchemas();

        for (int remaining = maxIterations; remaining > 0; remaining--) {
            checkCancelled(cancelled);
            ChatRequest request = new ChatRequest(modelInput(state), schemas, options);
            int iteration = maxIterations - remaining + 1;
            eventConsumer.accept(AgentEvent.modelCallStart(runId, iteration));
            checkCancelled(cancelled);
            long start = System.nanoTime();
            ChatResponse response = callModel(request, context, cancelled);
            checkCancelled(cancelled);
            eventConsumer.accept(AgentEvent.modelCallEnd(runId, iteration, elapsedSince(start), response.getUsage()));
            checkCancelled(cancelled);
            if ("length".equals(response.getFinishReason())) {
                throw new IllegalStateException("模型输出被截断，无法完成本轮对话");
            }
            Msg reply = response.getMessage();
            List<ToolUseBlock> calls = reply.getContentBlocks(ToolUseBlock.class);
            state.addMessage(reply);
            if (calls.isEmpty()) {
                if (reply.getTextContent().isBlank() || "tool_calls".equals(response.getFinishReason())) {
                    throw new IllegalStateException("模型未返回完整的回答或工具请求");
                }
                // 只有收到完整最终答复才提交工作副本，避免保存失配的工具请求和结果。
                stateStore.save(state);
                return reply;
            }

            // 没有下一次推理机会时，不执行无法反馈结果的工具，避免无效的外部操作。
            if (remaining == 1) break;
            executeTools(calls, state, context, eventConsumer, runId, iteration, cancelled);
        }
        throw new IllegalStateException(name + " 已达到最大推理次数：" + maxIterations);
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException("Agent 调用已取消");
    }

    private static Duration elapsedSince(long start) {
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private List<Msg> modelInput(AgentState state) {
        // 系统提示只在组装模型输入时放到最前面，不进入会话历史。
        List<Msg> history = state.getContext();
        if (systemMessage == null) return history;
        List<Msg> messages = new ArrayList<>(history.size() + 1);
        messages.add(systemMessage);
        messages.addAll(history);
        return messages;
    }

    /** 先检查整批调用编号，再执行工具。工具失败结果与成功结果一样交给下一轮模型判断。 */
    private void executeTools(List<ToolUseBlock> calls, AgentState state, RuntimeContext context,
            Consumer<AgentEvent> eventConsumer, String runId, int iteration,
            BooleanSupplier cancelled)
            throws InterruptedException {
        Set<String> ids = new HashSet<>();
        for (ToolUseBlock call : calls) {
            if (!ids.add(call.getCallId())) {
                throw new IllegalStateException("同一轮的工具调用编号不能重复");
            }
        }
        for (ToolUseBlock call : calls) {
            checkCancelled(cancelled);
            eventConsumer.accept(AgentEvent.toolCallStart(runId, iteration, call.getCallId(), call.getName()));
            checkCancelled(cancelled);
            long start = System.nanoTime();
            ToolResultBlock result = callTool(call, context);
            checkCancelled(cancelled);
            eventConsumer.accept(AgentEvent.toolCallEnd(
                    runId, iteration, call.getCallId(), call.getName(), elapsedSince(start), result.isError()));
            // 工具结果按调用顺序入历史，供下一次模型推理使用。
            state.addMessage(Msg.tool(result));
        }
    }

    private ChatResponse callModel(ChatRequest original, RuntimeContext context, BooleanSupplier cancelled)
            throws InterruptedException {
        ChatRequest request = original;
        for (Middleware middleware : middlewares) {
            request = Objects.requireNonNull(middleware.beforeModel(request, context), "beforeModel result");
        }
        // 反向包装，让先注册的中间件位于最外层、最先拿到调用。
        ModelHandler handler = current -> {
            // 在所有中间件完成请求改写后计算预算，包含 Skill 提示和工具定义。
            checkCancelled(cancelled);
            ChatRequest prepared = compression == null ? current : compression.compress(current);
            checkCancelled(cancelled);
            return model.chat(prepared);
        };
        for (int i = middlewares.size() - 1; i >= 0; i--) {
            Middleware middleware = middlewares.get(i);
            ModelHandler next = handler;
            handler = current -> middleware.wrapModelCall(current, next);
        }
        ChatResponse response = handler.handle(request);
        for (Middleware middleware : middlewares) {
            response = Objects.requireNonNull(middleware.afterModel(request, response, context), "afterModel result");
        }
        return response;
    }

    private ToolResultBlock callTool(ToolUseBlock call, RuntimeContext context)
            throws InterruptedException {
        // 工具调用沿用同样的包装顺序，最终由 Toolkit 分发。
        ToolHandler handler = toolkit::execute;
        for (int i = middlewares.size() - 1; i >= 0; i--) {
            Middleware middleware = middlewares.get(i);
            ToolHandler next = handler;
            handler = (current, toolContext) -> middleware.wrapToolCall(current, toolContext, next);
        }
        return handler.handle(call, context.getToolContext());
    }

    /** 只需指定模型即可构建；未指定存储时，每个实例使用独立的内存存储。 */
    public static final class Builder {
        /** 默认显示名，便于定位超过推理上限的智能体。 */
        private String name = "ReActAgent";
        /** 可选的系统指令，默认不添加。 */
        private String systemPrompt;
        /** 必填的模型实现。 */
        private ChatModel model;
        /** 可选工具集，默认不提供工具。 */
        private Toolkit toolkit;
        /** 可选会话存储，默认仅在当前进程中保留。 */
        private AgentStateStore stateStore;
        /** 默认沿用模型自身的生成参数。 */
        private GenerateOptions options = GenerateOptions.DEFAULT;
        /** 每轮对话最多调用模型十次，可调整为任意正整数。 */
        private int maxIterations = 10;
        /** 按注册顺序保存的中间件，构建 Agent 时复制为只读列表。 */
        private final List<Middleware> middlewares = new ArrayList<>();

        /** 可选的自定义压缩管道，未配置且未禁用时按模型窗口生成默认管道。 */
        private CompressionPipeline compression;
        /** 是否显式关闭上下文压缩及本地输入预算检查。 */
        private boolean compressionDisabled;

        private Builder() {}

        /** 替换默认压缩管道；在关闭后调用可重新启用压缩。 */
        public Builder compression(CompressionPipeline compression) {
            this.compression = Objects.requireNonNull(compression, "compression");
            compressionDisabled = false;
            return this;
        }

        /** 关闭默认或自定义压缩，不再执行本地窗口检查。 */
        public Builder disableCompression() {
            compression = null;
            compressionDisabled = true;
            return this;
        }

        public Builder name(String name) {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("智能体名称不能为空");
            this.name = name;
            return this;
        }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        public Builder model(ChatModel model) {
            this.model = Objects.requireNonNull(model, "model");
            return this;
        }

        public Builder toolkit(Toolkit toolkit) {
            this.toolkit = Objects.requireNonNull(toolkit, "toolkit");
            return this;
        }

        public Builder stateStore(AgentStateStore stateStore) {
            this.stateStore = Objects.requireNonNull(stateStore, "stateStore");
            return this;
        }

        public Builder options(GenerateOptions options) {
            this.options = Objects.requireNonNull(options, "options");
            return this;
        }

        public Builder maxIterations(int maxIterations) {
            if (maxIterations <= 0) throw new IllegalArgumentException("最大推理次数必须为正数");
            this.maxIterations = maxIterations;
            return this;
        }

        public Builder middleware(Middleware middleware) {
            middlewares.add(Objects.requireNonNull(middleware, "middleware"));
            return this;
        }

        public ReActAgent build() {
            return new ReActAgent(this);
        }
    }
}
