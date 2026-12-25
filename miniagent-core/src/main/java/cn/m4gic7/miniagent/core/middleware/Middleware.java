package cn.m4gic7.miniagent.core.middleware;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.tool.ToolContext;

/** 模型调用及工具执行的可组合扩展点。beforeModel 可返回替换后的请求；afterModel 可替换响应。 */
public interface Middleware {
    default ChatRequest beforeModel(ChatRequest request, RuntimeContext context) {
        return request;
    }

    default ChatResponse afterModel(ChatRequest request, ChatResponse response, RuntimeContext context) {
        return response;
    }

    default ChatResponse wrapModelCall(ChatRequest request, ModelHandler next) throws InterruptedException {
        return next.handle(request);
    }

    default ToolResultBlock wrapToolCall(ToolUseBlock call, ToolContext context, ToolHandler next)
            throws InterruptedException {
        return next.handle(call, context);
    }
}
