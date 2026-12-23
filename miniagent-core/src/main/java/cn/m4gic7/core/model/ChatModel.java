package cn.m4gic7.core.model;

/** 同步执行一次模型推理。会话历史由调用方提供，工具调用只返回请求，不在模型层执行。 */
@FunctionalInterface
public interface ChatModel {
    ChatResponse chat(ChatRequest request);
}
