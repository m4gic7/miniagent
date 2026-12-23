package cn.m4gic7.core.message;

import java.util.Objects;

/** 工具执行结果，建议通过 ToolUseBlock.success 或 failure 创建，避免手动匹配调用。 */
public final class ToolResultBlock implements ContentBlock {
    private final String callId;
    private final String name;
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

    public String getCallId() {
        return callId;
    }

    public String getName() {
        return name;
    }

    public String getOutput() {
        return output;
    }

    public boolean isError() {
        return isError;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof ToolResultBlock)) {
            return false;
        }
        ToolResultBlock other = (ToolResultBlock) obj;
        return callId.equals(other.callId)
                && name.equals(other.name)
                && output.equals(other.output)
                && isError == other.isError;
    }

    @Override
    public int hashCode() {
        return Objects.hash(callId, name, output, isError);
    }
}
