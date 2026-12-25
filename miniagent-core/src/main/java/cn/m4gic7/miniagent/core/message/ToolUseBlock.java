package cn.m4gic7.miniagent.core.message;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 模型请求调用工具。callId 标识本次调用，同名工具也可以在一轮内调用多次。 */
public final class ToolUseBlock implements ContentBlock {
    /** 模型分配的调用编号，工具结果通过此编号与请求配对。 */
    private final String callId;
    /** 模型请求调用的工具注册名。 */
    private final String name;
    /** 模型提供的参数名与参数值映射，保留显式传入的 null 值。 */
    private final Map<String, Object> input;

    public ToolUseBlock(String callId, String name, Map<String, Object> input) {
        if (callId == null || callId.isBlank() || name == null || name.isBlank()) {
            throw new IllegalArgumentException("callId and name must not be blank");
        }
        // 仅复制顶层参数，保留 JSON 中显式传入的 null。
        input = Collections.unmodifiableMap(new LinkedHashMap<>(input));
        this.callId = callId;
        this.name = name;
        this.input = input;
    }

    public String getCallId() {
        return callId;
    }

    public String getName() {
        return name;
    }

    public Map<String, Object> getInput() {
        return input;
    }

    public ToolResultBlock success(String output) {
        return new ToolResultBlock(callId, name, output, false);
    }

    public ToolResultBlock failure(String error) {
        return new ToolResultBlock(callId, name, error, true);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof ToolUseBlock)) {
            return false;
        }
        ToolUseBlock other = (ToolUseBlock) obj;
        return callId.equals(other.callId)
                && name.equals(other.name)
                && input.equals(other.input);
    }

    @Override
    public int hashCode() {
        return Objects.hash(callId, name, input);
    }
}
