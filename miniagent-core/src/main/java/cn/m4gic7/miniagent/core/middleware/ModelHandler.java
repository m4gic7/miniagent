package cn.m4gic7.miniagent.core.middleware;

import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;

@FunctionalInterface
public interface ModelHandler {
    ChatResponse handle(ChatRequest request) throws InterruptedException;
}
