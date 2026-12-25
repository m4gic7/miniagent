package cn.m4gic7.miniagent.core.tool;

import static org.junit.jupiter.api.Assertions.*;

import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;

class AnnotatedToolTest {
    static class OrderTools {
        /** 统计实际进入业务方法的次数，确认无效请求在调用前被拦截。 */
        private int calls;

        @Tool(name = "lookup", description = "查询订单")
        public String query(@ToolParam(name = "id", description = "订单编号") Long id,
                            ToolContext context, @ToolParam(name = "detail", required = false) Boolean detail) {
            calls++;
            return context.getUserId() + ":" + id + ":" + detail;
        }

        @Tool
        public List<Long> batch(@ToolParam(name = "orders") List<Order> orders) {
            return orders.stream().map(order -> order.id).toList();
        }

        public void ignored() { fail(); }
    }

    static class Order {
        /** 模型传来的订单编号。 */
        public Long id;
    }

    @Test
    void registersMultipleMethodsAndInjectsContext() throws Exception {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new OrderTools());
        assertEquals(2, toolkit.getSchemas().size());
        ToolSchema lookup = toolkit.getSchemas().stream().filter(s -> s.getName().equals("lookup"))
                .findFirst().orElseThrow();
        assertEquals("查询订单", lookup.getDescription());
        assertEquals(List.of("id"), lookup.getParameters().get("required"));
        assertEquals(Map.of("id", Map.of("type", "integer", "description", "订单编号"),
                "detail", Map.of("type", "boolean")), lookup.getParameters().get("properties"));
        ToolUseBlock call = new ToolUseBlock("c", "lookup", Map.of("id", 42));
        assertEquals(call.success("alice:42:null"), toolkit.execute(call, new ToolContext("alice", "s")));
        ToolUseBlock batch = new ToolUseBlock("b", "batch", Map.of("orders", List.of(Map.of("id", 7))));
        assertEquals(batch.success("[7]"), toolkit.execute(batch));
    }

    @Test
    void invalidInputNeverInvokesMethod() throws Exception {
        Toolkit toolkit = new Toolkit();
        OrderTools orders = new OrderTools();
        toolkit.registerTool(orders);
        for (var input : List.<Map<String, Object>>of(Map.of(), Map.of("id", 1.5),
                Map.of("id", "wrong"), Map.of("id", 1, "context", "fake"))) {
            assertTrue(toolkit.execute(new ToolUseBlock("c", "lookup", input)).isError());
        }
        assertEquals(0, orders.calls);
    }

    @Test
    void invalidRegistrationIsAtomic() {
        Toolkit toolkit = new Toolkit();
        assertThrows(IllegalArgumentException.class, () -> toolkit.registerTool(new Object() {
            @Tool public int good() { return 1; }
            @Tool public int bad(int missingAnnotation) { return 2; }
        }));
        assertThrows(IllegalArgumentException.class, () -> toolkit.registerTool(new Object() {
            @Tool(name = "same") public int first() { return 1; }
            @Tool(name = "same") public int second() { return 2; }
        }));
        assertTrue(toolkit.getSchemas().isEmpty());
    }

    @Test
    void unwrapsBusinessExceptionsWithoutExposingDetails() throws Exception {
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new Object() {
            @Tool public void interrupt() throws InterruptedException { throw new InterruptedException(); }
            @Tool public void cancel() { throw new CancellationException(); }
            @Tool public void error() { throw new IllegalStateException("内部信息"); }
        });
        assertThrows(InterruptedException.class,
                () -> toolkit.execute(new ToolUseBlock("i", "interrupt", Map.of())));
        assertThrows(CancellationException.class,
                () -> toolkit.execute(new ToolUseBlock("c", "cancel", Map.of())));
        ToolUseBlock call = new ToolUseBlock("e", "error", Map.of());
        assertEquals(call.failure("工具执行失败"), toolkit.execute(call));
    }
}
