package cn.m4gic7.miniagent.examples;

import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatResponse;

/** 用本地回声模型演示最小调用。 */
public class QuickStartExample {
    public static void main(String[] args) throws InterruptedException {
        ChatModel model = request -> {
            String input = request.getMessages().getLast().getTextContent();
            return new ChatResponse(Msg.assistant("收到消息：" + input), null, "stop");
        };
        var agent = ReActAgent.builder().model(model).build();
        var reply = agent.callBlocking(Msg.user("你好，MiniAgent"), new RuntimeContext("demo", "hello"));
        System.out.println(reply.getTextContent());
    }
}
