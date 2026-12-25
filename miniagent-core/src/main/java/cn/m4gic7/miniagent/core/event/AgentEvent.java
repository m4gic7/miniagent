package cn.m4gic7.miniagent.core.event;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.model.TokenUsage;
import java.time.Duration;

/** 一次执行中的只读通知；只有 AGENT_RESULT 携带最终回复，进度事件不暴露提示词、工具参数或工具输出。 */
public final class AgentEvent {
    /** 事件种类，决定哪些字段有值。 */
    private final AgentEventType type;
    /** 本次调用的唯一标识；同一次调用的所有事件共享它。 */
    private final String runId;
    /** 从 1 开始的推理轮次；Agent 生命周期事件为 null。 */
    private final Integer iteration;
    /** 工具调用编号；非工具事件为 null。 */
    private final String toolCallId;
    /** 工具名称；非工具事件为 null。 */
    private final String toolName;
    /** 对应阶段的耗时；开始事件为 null。 */
    private final Duration elapsed;
    /** 模型返回的用量；未报告或非模型结束事件为 null。 */
    private final TokenUsage usage;
    /** 工具结果是否失败（包括被中间件拒绝）；非工具结束事件为 null。 */
    private final Boolean toolError;
    /** 异常类名，不含异常消息；非 Agent 失败事件为 null。 */
    private final String errorType;
    /** Agent 最终结果；仅 AGENT_RESULT 有值。 */
    private final Msg result;

    private AgentEvent(AgentEventType type, String runId, Integer iteration, String toolCallId,
            String toolName, Duration elapsed, TokenUsage usage, Boolean toolError, String errorType) {
        this(type, runId, iteration, toolCallId, toolName, elapsed, usage, toolError, errorType, null);
    }

    private AgentEvent(AgentEventType type, String runId, Integer iteration, String toolCallId,
            String toolName, Duration elapsed, TokenUsage usage, Boolean toolError, String errorType,
            Msg result) {
        this.type = type;
        this.runId = runId;
        this.iteration = iteration;
        this.toolCallId = toolCallId;
        this.toolName = toolName;
        this.elapsed = elapsed;
        this.usage = usage;
        this.toolError = toolError;
        this.errorType = errorType;
        this.result = result;
    }

    public static AgentEvent agentStart(String runId) {
        return new AgentEvent(AgentEventType.AGENT_START, runId, null, null, null, null, null, null, null);
    }

    public static AgentEvent modelCallStart(String runId, int iteration) {
        return new AgentEvent(AgentEventType.MODEL_CALL_START, runId, iteration, null, null, null, null, null, null);
    }

    public static AgentEvent modelCallEnd(String runId, int iteration, Duration elapsed, TokenUsage usage) {
        return new AgentEvent(AgentEventType.MODEL_CALL_END, runId, iteration, null, null, elapsed, usage, null, null);
    }

    public static AgentEvent toolCallStart(String runId, int iteration, String callId, String name) {
        return new AgentEvent(AgentEventType.TOOL_CALL_START, runId, iteration, callId, name, null, null, null, null);
    }

    public static AgentEvent toolCallEnd(String runId, int iteration, String callId, String name,
            Duration elapsed, boolean error) {
        return new AgentEvent(AgentEventType.TOOL_CALL_END, runId, iteration, callId, name, elapsed, null, error, null);
    }

    public static AgentEvent agentResult(String runId, Msg result) {
        return new AgentEvent(AgentEventType.AGENT_RESULT, runId, null, null, null, null, null, null, null, result);
    }

    public static AgentEvent agentEnd(String runId, Duration elapsed) {
        return new AgentEvent(AgentEventType.AGENT_END, runId, null, null, null, elapsed, null, null, null);
    }

    public static AgentEvent agentError(String runId, Duration elapsed, String errorType) {
        return new AgentEvent(AgentEventType.AGENT_ERROR, runId, null, null, null, elapsed, null, null, errorType);
    }

    public AgentEventType getType() { return type; }
    public String getRunId() { return runId; }
    public Integer getIteration() { return iteration; }
    public String getToolCallId() { return toolCallId; }
    public String getToolName() { return toolName; }
    public Duration getElapsed() { return elapsed; }
    public TokenUsage getUsage() { return usage; }
    public Boolean getToolError() { return toolError; }
    public String getErrorType() { return errorType; }
    public Msg getResult() { return result; }
}
