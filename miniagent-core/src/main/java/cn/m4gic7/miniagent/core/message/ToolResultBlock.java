package cn.m4gic7.miniagent.core.message;

import java.util.Objects;
import lombok.Data;
import lombok.ToString;

/** 工具执行结果，建议通过 ToolUseBlock.success 或 failure 创建，避免手动匹配调用。 */
@Data
public final class ToolResultBlock implements ContentBlock {
    private final String callId;
    private final String name;
    @ToString.Exclude
    private final String output;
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
