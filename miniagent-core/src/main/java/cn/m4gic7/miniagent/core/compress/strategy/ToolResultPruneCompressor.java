package cn.m4gic7.miniagent.core.compress.strategy;

import cn.m4gic7.miniagent.core.compress.CompressionContext;
import cn.m4gic7.miniagent.core.compress.ContextCompressor;
import cn.m4gic7.miniagent.core.message.ContentBlock;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import java.util.ArrayList;
import java.util.List;

/** 仅省略旧轮次中的长工具输出，保留编号、名称和错误标记。 */
public final class ToolResultPruneCompressor implements ContextCompressor {
    /** 替换旧工具输出的占位文本，保留工具请求和结果的配对关系。 */
    private static final String OMITTED = "[旧工具输出已省略]";

    @Override
    public List<Msg> compress(CompressionContext context) {
        List<Msg> history = new ArrayList<>(context.history());
        for (int i = 0; i < history.size(); i++) {
            Msg msg = history.get(i);
            if (msg.getRole() != MsgRole.TOOL) continue;
            List<ContentBlock> blocks = new ArrayList<>();
            for (ToolResultBlock result : msg.getContentBlocks(ToolResultBlock.class)) {
                // 短结果直接保留，避免占位文本比原始输出更长。
                blocks.add(result.getOutput().length() <= OMITTED.length() ? result
                        : new ToolResultBlock(result.getCallId(), result.getName(), OMITTED, result.isError()));
            }
            history.set(i, new Msg(MsgRole.TOOL, msg.getName(), blocks));
        }
        return history;
    }
}
