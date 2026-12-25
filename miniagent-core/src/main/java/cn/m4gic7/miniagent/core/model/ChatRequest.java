package cn.m4gic7.miniagent.core.model;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import java.util.List;
import java.util.Objects;
import lombok.Data;
import lombok.ToString;

/** 一轮推理的完整输入。按对话顺序保留消息，工具列表为空表示本轮不提供工具。 */
@Data
public final class ChatRequest {
    /** 按对话顺序发送给模型的消息，至少一条。可包含系统提示、历史对话和工具执行结果。 */
    @ToString.Exclude
    private final List<Msg> messages;

    /** 本轮允许模型选择的工具定义。空列表表示不提供工具，不包含执行工具的代码。 */
    private final List<ToolSchema> tools;

    /** 本轮生成参数，不能为 null。使用 GenerateOptions.DEFAULT 时由模型决定各项默认值。 */
    private final GenerateOptions options;

    public ChatRequest(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
        messages = List.copyOf(messages);
        if (messages.isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }
        tools = List.copyOf(tools);
        Objects.requireNonNull(options, "options");
        this.messages = messages;
        this.tools = tools;
        this.options = options;
    }

    public ChatRequest(List<Msg> messages) {
        this(messages, List.of(), GenerateOptions.DEFAULT);
    }
}
