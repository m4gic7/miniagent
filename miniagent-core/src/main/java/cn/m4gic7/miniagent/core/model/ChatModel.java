package cn.m4gic7.miniagent.core.model;

/** 同步执行一次模型推理。会话历史由调用方提供，工具调用只返回请求，不在模型层执行。 */
@FunctionalInterface
public interface ChatModel {
    ChatResponse chat(ChatRequest request);

    /** 输入和输出共用的上下文窗口，单位为 Token；0 表示模型未声明。 */
    default int getContextWindowSize() {
        return 0;
    }
}
