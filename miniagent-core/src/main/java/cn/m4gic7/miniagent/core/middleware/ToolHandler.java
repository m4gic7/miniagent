package cn.m4gic7.miniagent.core.middleware;

import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.tool.ToolContext;

@FunctionalInterface
public interface ToolHandler {
    ToolResultBlock handle(ToolUseBlock call, ToolContext context) throws InterruptedException;
}
