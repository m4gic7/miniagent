package cn.m4gic7.miniagent.core.model;

import java.util.Objects;

/** 模型服务报告的单次推理用量，各项均为非负数。 */
public final class TokenUsage {
    /** 本次输入消耗的 Token 数，通常包含历史消息和工具定义。 */
    private final int inputTokens;

    /** 本次生成的 Token 数，除了回复正文，还可能包括工具调用参数。 */
    private final int outputTokens;

    /** 服务报告的总 Token 数，保留原值，不在本地按输入和输出重新计算。 */
    private final int totalTokens;

    public TokenUsage(int inputTokens, int outputTokens, int totalTokens) {
        if (inputTokens < 0 || outputTokens < 0 || totalTokens < 0) {
            throw new IllegalArgumentException("token counts must be non-negative");
        }
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.totalTokens = totalTokens;
    }

    public int getInputTokens() {
        return inputTokens;
    }

    public int getOutputTokens() {
        return outputTokens;
    }

    public int getTotalTokens() {
        return totalTokens;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof TokenUsage other
                && inputTokens == other.inputTokens
                && outputTokens == other.outputTokens
                && totalTokens == other.totalTokens;
    }

    @Override
    public int hashCode() {
        return Objects.hash(inputTokens, outputTokens, totalTokens);
    }
}
