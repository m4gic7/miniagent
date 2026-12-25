package cn.m4gic7.miniagent.examples;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.m4gic7.miniagent.core.agent.Agent;
import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.model.openai.OpenAiChatModel;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** 真实 DeepSeek 联调：设置 DEEPSEEK_API_KEY 和 -Ddeepseek.live=true 后才会产生 API 调用费用。 */
@EnabledIfSystemProperty(named = "deepseek.live", matches = "true")
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = "\\S+")
class DeepSeekAgentTest {
    @Test
    void queriesOrderAndRecallsTrackingNumber() {
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl("https://api.deepseek.com")
                .apiKey(System.getenv("DEEPSEEK_API_KEY"))
                .model("deepseek-flash")
                .build();

        OrderTools orders = new OrderTools();
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(orders);
        Agent agent = ReActAgent.builder()
                .systemPrompt("你是订单助手。首次查询必须使用工具，已有查询结果时直接根据对话历史回答。原样保留物流单号。")
                .model(model)
                .toolkit(toolkit)
                .maxIterations(3)
                .build();

        // 单号随机生成且不写入提示词，只有调用本地工具才能获得。
        Msg first = agent.call(Msg.user("请查询订单 123 的物流单号。"), new RuntimeContext("demo", "orders")).block();
        System.out.println("首次查询：" + first.getTextContent());
        assertEquals(1, orders.calls, "应调用一次本地查询工具");
        assertTrue(first.getTextContent().contains(orders.trackingNo), "模型应返回工具提供的单号");

        // 重建同一身份的上下文，验证历史恢复，而非再次查询。
        Msg next = agent.call(Msg.user("不要调用工具，只重复刚才的物流单号。"), new RuntimeContext("demo", "orders")).block();
        System.out.println("会话追问：" + next.getTextContent());
        assertEquals(1, orders.calls, "追问不应再次查询订单");
        assertTrue(next.getTextContent().contains(orders.trackingNo), "追问应能找回上一轮的单号");
    }

    /** 本地模拟订单服务，不访问真实订单或用户数据。 */
    static final class OrderTools {
        /** 本次测试专用的物流单号。 */
        private final String trackingNo = "SF" + UUID.randomUUID().toString().substring(0, 8);

        /** 统计实际进入 Java 工具方法的次数。 */
        private int calls;

        @Tool(description = "按订单编号查询物流单号")
        public String queryOrder(@ToolParam(name = "orderId", description = "订单编号") long orderId) {
            calls++;
            assertEquals(123L, orderId, "工具应收到用户指定的订单编号");
            System.out.println("执行本地工具：queryOrder(" + orderId + ")");
            return trackingNo;
        }
    }
}
