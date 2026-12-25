package cn.m4gic7.miniagent.core.message;

public enum MsgRole {
    /** 系统指令，约束模型本次推理的行为。 */
    SYSTEM,
    /** 用户提交的消息，标记新一轮对话的开始。 */
    USER,
    /** 模型生成的回答或工具调用请求。 */
    ASSISTANT,
    /** 工具执行后返回给模型的结果。 */
    TOOL
}
