package cn.m4gic7.core.middleware;

import cn.m4gic7.core.model.ChatRequest;
import cn.m4gic7.core.model.ChatResponse;

@FunctionalInterface
public interface ModelHandler {
    ChatResponse handle(ChatRequest request) throws InterruptedException;
}
