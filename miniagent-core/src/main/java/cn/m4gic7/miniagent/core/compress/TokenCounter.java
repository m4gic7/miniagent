package cn.m4gic7.miniagent.core.compress;

import cn.m4gic7.miniagent.core.message.ContentBlock;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.TextBlock;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** 完整请求计数器。仅支持整包分词的模型仍可直接传入 lambda。 */
@FunctionalInterface
public interface TokenCounter {
    int count(ChatRequest request);

    /** 请求总量等于各条消息和工具定义之和时，滑窗可以复用固定开销。 */
    interface Additive extends TokenCounter {
        int countText(String text);

        int countMessage(Msg message);

        int countTools(List<ToolSchema> tools);

        default int countMessages(List<Msg> messages) {
            int total = 0;
            for (Msg message : messages) {
                total = Math.addExact(total, countMessage(message));
            }
            return total;
        }

        @Override
        default int count(ChatRequest request) {
            return Math.addExact(countMessages(request.getMessages()), countTools(request.getTools()));
        }
    }

    /** 默认分项估算器，不代表模型供应商的实际用量。 */
    static Additive estimated() {
        return new EstimatedTokenCounter();
    }
}

/** 文本沿用每三个 UTF-8 字节约一个 Token 的估算；额外计入消息和工具的协议开销。 */
final class EstimatedTokenCounter implements TokenCounter.Additive {
    /** 将工具定义和调用参数序列化为 JSON，用于估算 Token 数。 */
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public int countText(String text) {
        long bytes = text.getBytes(StandardCharsets.UTF_8).length;
        return (int) ((bytes + 2) / 3);
    }

    @Override
    public int countMessage(Msg message) {
        long total = 12L + countText(message.getName());
        for (ContentBlock block : message.getContent()) {
            if (block instanceof TextBlock) {
                total += countText(((TextBlock) block).getText());
            } else if (block instanceof ToolUseBlock) {
                ToolUseBlock call = (ToolUseBlock) block;
                total += 12L + countText(call.getCallId()) + countText(call.getName()) + countJson(call.getInput());
            } else if (block instanceof ToolResultBlock) {
                ToolResultBlock result = (ToolResultBlock) block;
                total += 12L + countText(result.getCallId()) + countText(result.getName()) + countText(result.getOutput());
                if (result.isError()) total += countText("工具执行失败：");
            } else {
                throw new IllegalArgumentException("无法估算内容块：" + block.getClass().getName());
            }
        }
        return Math.toIntExact(total);
    }

    @Override
    public int countTools(List<ToolSchema> tools) {
        long total = 0;
        for (ToolSchema tool : tools) {
            total += 16L + countJson(tool);
        }
        return Math.toIntExact(total);
    }

    /** 只序列化工具定义和调用参数，不重复计算消息正文。 */
    private int countJson(Object value) {
        try {
            return countText(JSON.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("无法估算工具数据大小", e);
        }
    }
}
