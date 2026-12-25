package cn.m4gic7.miniagent.examples;

import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import java.util.Map;

public class ToolCallExample {
    @Tool(description = "查询示例订单的物流单号")
    public String queryOrder(@ToolParam(name = "orderId") long orderId) {
        return "订单 " + orderId + " 的物流单号为 SF" + orderId;
    }

    public static void main(String[] args) throws InterruptedException {
        var toolkit = new Toolkit();
        toolkit.registerTool(new ToolCallExample());
        var agent = ReActAgent.builder()
                .model(DemoModels.callTool("queryOrder", Map.of("orderId", 123)))
                .toolkit(toolkit)
                .build();
        var reply = agent.callBlocking(Msg.user("查询订单 123"), new RuntimeContext("demo", "orders"));
        System.out.println(reply.getTextContent());
    }
}
