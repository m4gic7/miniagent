package cn.m4gic7.miniagent.examples;

import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import java.util.Map;

final class DemoModels {
    private DemoModels() {}

    /** 模拟两次模型响应。先请求调用指定工具，再复述框架实际执行得到的结果。 */
    static ChatModel callTool(String name, Map<String, Object> input) {
        return request -> {
            Msg last = request.getMessages().getLast();
            if (last.getRole() == MsgRole.USER) {
                var call = new ToolUseBlock("demo-call", name, input);
                return new ChatResponse(Msg.assistant(call), null, "tool_calls");
            }
            var result = last.getContentBlocks(ToolResultBlock.class).getFirst();
            if (result.isError()) throw new IllegalStateException(result.getOutput());
            return new ChatResponse(Msg.assistant(result.getOutput()), null, "stop");
        };
    }
}
