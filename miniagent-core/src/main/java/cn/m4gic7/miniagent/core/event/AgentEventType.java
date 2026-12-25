package cn.m4gic7.miniagent.core.event;

/** 一次 Agent 调用可产生的进度和终态事件。 */
public enum AgentEventType {
    /** 订阅后开始一次 Agent 调用。 */
    AGENT_START,
    /** 开始一次模型推理。 */
    MODEL_CALL_START,
    /** 模型已返回响应，记录耗时和可用的 Token 用量。 */
    MODEL_CALL_END,
    /** 准备执行指定工具。 */
    TOOL_CALL_START,
    /** 工具已返回结果，记录耗时和执行是否失败。 */
    TOOL_CALL_END,
    /** 本轮会话已保存，向订阅者返回最终回答。 */
    AGENT_RESULT,
    /** 本次 Agent 调用成功结束，记录总耗时。 */
    AGENT_END,
    /** 本次调用因异常终止，记录异常类型和耗时。 */
    AGENT_ERROR
}
