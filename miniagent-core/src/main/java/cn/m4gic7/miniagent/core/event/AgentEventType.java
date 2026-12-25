package cn.m4gic7.miniagent.core.event;

/** 一次 Agent 调用可产生的进度和终态事件。 */
public enum AgentEventType {
    AGENT_START,
    MODEL_CALL_START,
    MODEL_CALL_END,
    TOOL_CALL_START,
    TOOL_CALL_END,
    AGENT_RESULT,
    AGENT_END,
    AGENT_ERROR
}
