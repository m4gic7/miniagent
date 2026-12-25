package cn.m4gic7.miniagent.core.message;

import java.util.Objects;
import lombok.Data;
import lombok.ToString;

/** 工具执行结果，建议通过 ToolUseBlock.success 或 failure 创建，避免手动匹配调用。 */
@Data
public final class ToolResultBlock implements ContentBlock {
    /** 对应工具请求的调用编号，成功和失败时均与原请求一致。 */
    private final String callId;
    /** 产生此结果的工具注册名。 */
    private final String name;
    /** 返回给模型的工具输出，失败时保存错误说明。 */
    @ToString.Exclude
    private final String output;
    /** 本次工具调用是否失败，供模型和事件监听方区分结果状态。 */
    private final boolean isError;

    public ToolResultBlock(String callId, String name, String output, boolean isError) {
        if (callId == null || callId.isBlank() || name == null || name.isBlank()) {
            throw new IllegalArgumentException("callId and name must not be blank");
        }
        Objects.requireNonNull(output, "output");
        this.callId = callId;
        this.name = name;
        this.output = output;
        this.isError = isError;
    }
}
