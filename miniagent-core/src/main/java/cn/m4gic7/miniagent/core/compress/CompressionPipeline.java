package cn.m4gic7.miniagent.core.compress;

import cn.m4gic7.miniagent.core.compress.strategy.SlidingWindowCompressor;
import cn.m4gic7.miniagent.core.compress.strategy.ToolResultPruneCompressor;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/** 每次请求独立执行，按注册顺序逐级压缩。只改变模型视图，不写入会话存储。 */
public final class CompressionPipeline {
    /** 模型输入和输出共用的窗口大小。 */
    private final int window;
    /** 为模型生成回复预留的 Token 数。 */
    private final int reserved;
    /** 完整输入达到此值时开始压缩。 */
    private final int trigger;
    /** 完整输入降至此值后停止执行后续算法。 */
    private final int target;
    /** 所有阶段共用的请求计数器。 */
    private final TokenCounter counter;
    /** 构建时固定的压缩算法执行顺序。 */
    private final List<ContextCompressor> stages;

    private CompressionPipeline(Builder b) {
        if (b.window <= 0 || b.reserved < 0 || b.reserved >= b.window) {
            throw new IllegalArgumentException("必须指定正数窗口，预留量须在 [0, window) 内");
        }
        if (!(0 < b.target && b.target < b.trigger && b.trigger <= 1)) {
            throw new IllegalArgumentException("要求 0 < targetRatio < triggerRatio <= 1");
        }
        if (b.stages.isEmpty()) throw new IllegalArgumentException("至少配置一个压缩算法");
        window = b.window;
        reserved = b.reserved;
        trigger = (int) Math.ceil(window * b.trigger);
        target = (int) (window * b.target);
        counter = b.counter;
        stages = Collections.unmodifiableList(new ArrayList<>(b.stages));
    }

    /** 未声明窗口时使用兜底预算。默认只清理旧工具结果和裁剪整轮历史，不调用摘要模型。 */
    public static CompressionPipeline defaults(int contextWindowSize) {
        return builder().contextWindow(contextWindowSize == 0 ? 128_000 : contextWindowSize)
                .add(new ToolResultPruneCompressor())
                .add(new SlidingWindowCompressor())
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 达到触发线或超过输入预算时启动压缩。未达到目标仍可发送，但不得超过输入上限。 */
    public ChatRequest compress(ChatRequest request) throws InterruptedException {
        Integer maxTokens = request.getOptions().getMaxTokens();
        // 配置预留量和模型输出上限都为回复留空间，取较大值而非重复扣除。
        int limit = window - Math.max(reserved, maxTokens == null ? 0 : maxTokens);
        if (limit <= 0) throw new IllegalStateException("预留输出 Token 已耗尽模型上下文窗口");
        int tokens = count(request);
        if (tokens < trigger && tokens <= limit) return request;

        List<Msg> messages = request.getMessages();
        // 最后一条 system 及之前的内容固定；最后一条 user 起的整轮（包括工具批次）固定。
        int start = 0;
        int end = 0;
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).getRole() == MsgRole.SYSTEM) start = i + 1;
            if (messages.get(i).getRole() == MsgRole.USER) end = i;
        }
        ChatRequest best = request;
        if (start < end) {
            List<Msg> prefix = messages.subList(0, start);
            List<Msg> tail = messages.subList(end, messages.size());
            List<Msg> history = messages.subList(start, end);
            RequestBudget budget = new RequestBudget(request, prefix, tail, history, tokens);
            int goal = Math.min(target, limit);
            for (ContextCompressor stage : stages) {
                if (tokens <= goal || history.isEmpty()) break;
                CompressionContext context = new CompressionContext(history, tokens, goal, budget);
                if (!stage.supports(context)) continue;
                List<Msg> candidate = new ArrayList<>(stage.compress(context));
                if (candidate.equals(history)) continue;
                validate(candidate);
                int size = budget.countTokens(candidate);
                // 只把有效且更短的候选交给下一级，避免摘要反而扩大请求。
                if (size < tokens) {
                    best = budget.rebuild(candidate);
                    tokens = size;
                    history = candidate;
                }
            }
            // 分项试算只用于选择候选，发送前仍以完整请求计数为准。
            if (best != request && counter instanceof TokenCounter.Additive) tokens = count(best);
        }
        if (tokens > limit) {
            throw new IllegalStateException("压缩后输入仍超出预算：" + tokens + " > " + limit);
        }
        return best;
    }

    private int count(ChatRequest request) {
        int tokens = counter.count(request);
        if (tokens < 0) throw new IllegalArgumentException("Token 数不能为负");
        return tokens;
    }

    /** 仅在一次请求内复用固定开销，不把用户消息保存在共享管道上。 */
    final class RequestBudget {
        /** 压缩前的请求，重建候选请求时沿用其中的工具定义和生成参数。 */
        private final ChatRequest request;
        /** 保留到最后一条系统消息为止的前缀，没有系统消息时为空。 */
        private final List<Msg> prefix;
        /** 从最近一条用户消息开始的当前轮次，压缩时完整保留。 */
        private final List<Msg> tail;
        /** 系统提示、当前轮消息和工具定义的合计，仅用于可累加的计数器。 */
        private final int fixedTokens;

        RequestBudget(ChatRequest request, List<Msg> prefix, List<Msg> tail, List<Msg> history, int total) {
            this.request = request;
            this.prefix = prefix;
            this.tail = tail;
            // 首次完整计数已经包含工具定义，扣除旧历史即可，不再序列化工具。
            fixedTokens = counter instanceof TokenCounter.Additive
                    ? total - ((TokenCounter.Additive) counter).countMessages(history) : 0;
        }

        int countTokens(List<Msg> candidate) {
            if (counter instanceof TokenCounter.Additive) {
                int variable = ((TokenCounter.Additive) counter).countMessages(candidate);
                return Math.addExact(fixedTokens, variable);
            }
            // 自定义分词器可能依赖消息边界，不能假设各部分可直接相加。
            return count(rebuild(candidate));
        }

        ChatRequest rebuild(List<Msg> history) {
            List<Msg> messages = new ArrayList<>(prefix);
            messages.addAll(history);
            messages.addAll(tail);
            return new ChatRequest(messages, request.getTools(), request.getOptions());
        }
    }

    /** 每批工具调用必须在下一条非工具消息之前收齐结果，编号和名称都要匹配。 */
    private static void validate(List<Msg> history) {
        Map<String, String> pending = new HashMap<String, String>();
        for (Msg message : history) {
            if (message.getRole() == MsgRole.SYSTEM) throw new IllegalArgumentException("压缩不能插入系统指令");
            if (message.getRole() == MsgRole.TOOL) {
                for (ToolResultBlock result : message.getContentBlocks(ToolResultBlock.class)) {
                    if (!result.getName().equals(pending.remove(result.getCallId()))) {
                        throw new IllegalArgumentException("压缩后工具结果与调用不匹配");
                    }
                }
            } else {
                if (!pending.isEmpty()) throw new IllegalArgumentException("压缩后工具结果缺失");
                for (ToolUseBlock call : message.getContentBlocks(ToolUseBlock.class)) {
                    if (pending.put(call.getCallId(), call.getName()) != null) {
                        throw new IllegalArgumentException("压缩后工具调用编号重复");
                    }
                }
            }
        }
        if (!pending.isEmpty()) throw new IllegalArgumentException("压缩后工具结果缺失");
    }

    public static final class Builder {
        /** 模型输入与输出共享的上下文窗口大小，单位为 Token。 */
        private int window;
        /** 为回复预留的 Token 数，计算预算时与生成上限取较大值。 */
        private int reserved;
        /** 触发压缩的窗口占比，默认达到 85% 时开始压缩。 */
        private double trigger = 0.85;
        /** 压缩后的目标窗口占比，默认降至 50% 时停止后续策略。 */
        private double target = 0.50;
        /** 估算请求及候选历史 Token 数的计数器。 */
        private TokenCounter counter = TokenCounter.estimated();
        /** 按注册顺序尝试的压缩策略，达到目标后跳过剩余策略。 */
        private final List<ContextCompressor> stages = new ArrayList<>();

        private Builder() {}

        /** 必填，指定模型的上下文窗口大小。 */
        public Builder contextWindow(int tokens) {
            window = tokens;
            return this;
        }

        /** 预留输出空间，默认不额外预留。 */
        public Builder reservedTokens(int tokens) {
            reserved = tokens;
            return this;
        }

        /** 触发压缩的窗口占比，默认 85%。 */
        public Builder triggerRatio(double ratio) {
            trigger = ratio;
            return this;
        }

        /** 压缩后的目标窗口占比，默认 50%，必须低于触发比例。 */
        public Builder targetRatio(double ratio) {
            target = ratio;
            return this;
        }

        /** 指定模型对应的计数器，默认按消息和工具定义分项估算。 */
        public Builder tokenCounter(TokenCounter value) {
            counter = Objects.requireNonNull(value);
            return this;
        }


        /** 按注册顺序执行，每个阶段最多执行一次。 */
        public Builder add(ContextCompressor stage) {
            stages.add(Objects.requireNonNull(stage));
            return this;
        }

        /** 用上一级压缩后的预算判断是否启用该算法，同时保留算法自身的适用条件。 */
        public Builder addIf(Predicate<CompressionContext> condition, ContextCompressor stage) {
            Objects.requireNonNull(condition);
            Objects.requireNonNull(stage);
            return add(context -> condition.test(context) && stage.supports(context)
                    ? stage.compress(context) : context.history());
        }

        public CompressionPipeline build() {
            return new CompressionPipeline(this);
        }
    }
}
