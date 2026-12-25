package cn.m4gic7.miniagent.core.compress;

import cn.m4gic7.miniagent.core.message.Msg;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** history 仅包含可压缩的旧消息；计数始终包含系统提示、当前轮和工具定义。 */
public final class CompressionContext {
    /** 上一级接受的旧历史快照，不包含系统提示和当前轮。 */
    private final List<Msg> history;
    /** 当前完整请求的输入 Token 数。 */
    private final int currentTokens;
    /** 本次压缩的停止目标，不等同于模型窗口上限。 */
    private final int targetTokens;
    /** 将候选历史与固定消息、工具定义一起计数，避免算法各自估算。 */
    private final CompressionPipeline.RequestBudget budget;

    CompressionContext(List<Msg> history, int currentTokens, int targetTokens,
            CompressionPipeline.RequestBudget budget) {
        this.history = Collections.unmodifiableList(new ArrayList<>(history));
        this.currentTokens = currentTokens;
        this.targetTokens = targetTokens;
        this.budget = budget;
    }

    public List<Msg> history() {
        return history;
    }

    public int currentTokens() {
        return currentTokens;
    }

    public int targetTokens() {
        return targetTokens;
    }

    /** 计算替换旧历史后的完整输入大小，不需要调用方拼接固定消息。 */
    public int countTokens(List<Msg> candidate) {
        return budget.countTokens(candidate);
    }

    /** 距离目标还需要减少的 Token 数，可用于判断是否值得调用摘要模型。 */
    public int excessTokens() {
        return currentTokens - targetTokens;
    }
}
