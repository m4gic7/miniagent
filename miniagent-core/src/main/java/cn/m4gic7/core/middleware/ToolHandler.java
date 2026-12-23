package cn.m4gic7.core.middleware;

import cn.m4gic7.core.message.ToolResultBlock;
import cn.m4gic7.core.message.ToolUseBlock;
import cn.m4gic7.core.tool.ToolContext;

@FunctionalInterface
public interface ToolHandler {
    ToolResultBlock handle(ToolUseBlock call, ToolContext context) throws InterruptedException;
}
