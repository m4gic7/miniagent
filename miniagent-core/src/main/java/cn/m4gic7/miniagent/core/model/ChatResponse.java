package cn.m4gic7.miniagent.core.model;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import java.util.Objects;
import lombok.Data;
import lombok.ToString;

/** 模型回复可以同时包含正文和工具调用。服务未报告用量或结束原因时，对应字段为 null。 */
@Data
public final class ChatResponse {
    /** 模型生成的助手消息，可同时包含回复正文和一个或多个工具调用请求。 */
    @ToString.Exclude
    private final Msg message;

    /** 本次推理的 Token 消耗。服务未报告时为 null，不代表消耗为零。 */
    private final TokenUsage usage;

    /** 服务返回的结束原因，如 stop（自然结束）、length（达到长度上限）或 tool_calls（请求调用工具）。未报告时为 null。 */
    private final String finishReason;

    public ChatResponse(Msg message, TokenUsage usage, String finishReason) {
        Objects.requireNonNull(message, "message");
        if (message.getRole() != MsgRole.ASSISTANT) {
            throw new IllegalArgumentException("model response must be an assistant message");
        }
        this.message = message;
        this.usage = usage;
        this.finishReason = finishReason;
    }
}
