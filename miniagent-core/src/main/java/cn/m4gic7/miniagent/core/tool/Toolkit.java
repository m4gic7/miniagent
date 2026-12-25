package cn.m4gic7.miniagent.core.tool;

import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/** 按名称注册并同步执行工具。应在开始处理模型请求前完成注册。 */
public final class Toolkit {
    /** 将工具返回的业务对象转换成可放入工具结果消息的 JSON 文本。 */
    private static final ObjectWriter JSON = new ObjectMapper().writer();

    /** 按注册顺序保存工具实例，键为模型调用时使用的名称。 */
    private final Map<String, Tool<?>> tools = new LinkedHashMap<>();

    /** 同名工具不能覆盖已有实现，避免模型调用被意外分发给另一个工具。 */
    public void register(Tool<?> tool) {
        String name = tool.schema().getName();
        if (tools.putIfAbsent(name, tool) != null) {
            throw new IllegalArgumentException("重复注册工具：" + name);
        }
    }

    /** 整批注册工具；名称与已有工具或同批工具冲突时，不修改工具集。 */
    public void registerAll(List<? extends Tool<?>> batch) {
        Map<String, Tool<?>> pending = new LinkedHashMap<>();
        for (Tool<?> tool : batch) {
            String name = tool.schema().getName();
            if (tools.containsKey(name) || pending.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("重复注册工具：" + name);
            }
        }
        tools.putAll(pending);
    }

    /** 注册已有工具或扫描对象上的 @Tool 方法。整批校验通过后才写入，避免部分注册。 */
    public void registerTool(Object target) {
        Objects.requireNonNull(target, "target");
        if (target instanceof Tool<?> tool) {
            register(tool);
            return;
        }
        Map<String, Tool<?>> pending = new LinkedHashMap<>();
        for (var method : target.getClass().getMethods()) {
            if (method.isSynthetic() || !method.isAnnotationPresent(cn.m4gic7.miniagent.core.tool.annotation.Tool.class)) {
                continue;
            }
            Tool<?> tool = new ReflectiveFunctionTool(target, method);
            String name = tool.schema().getName();
            if (tools.containsKey(name) || pending.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("重复注册工具：" + name);
            }
        }
        if (pending.isEmpty()) {
            throw new IllegalArgumentException("未找到带 @Tool 的 public 方法：" + target.getClass().getName());
        }
        tools.putAll(pending);
    }

    /** 返回本轮可提供给 ChatRequest 的工具定义快照，不暴露工具实例。 */
    public List<ToolSchema> getSchemas() {
        return tools.values().stream().map(Tool::schema).toList();
    }

    /** 执行不依赖用户或会话身份的工具。 */
    public ToolResultBlock execute(ToolUseBlock call) throws InterruptedException {
        return execute(call, ToolContext.EMPTY);
    }

    /** 根据工具名分发调用。无论成功或失败，都通过原请求关联调用编号。 */
    public ToolResultBlock execute(ToolUseBlock call, ToolContext context) throws InterruptedException {
        Objects.requireNonNull(context, "context");
        Tool<?> tool = tools.get(call.getName());
        if (tool == null) {
            return call.failure("未注册的工具：" + call.getName());
        }

        Object result;
        try {
            result = tool.execute(call.getInput(), context);
        } catch (InterruptedException | CancellationException e) {
            throw e;
        } catch (Tool.ExecutionFailure e) {
            return call.failure(e.getMessage());
        } catch (Exception e) {
            // 不向模型暴露业务异常中的内部地址、用户信息或堆栈。
            return call.failure("工具执行失败");
        }

        if (result instanceof String text) {
            return call.success(text);
        }
        try {
            // null 也按 JSON 处理，避免与空字符串混淆。
            return call.success(JSON.writeValueAsString(result));
        } catch (JsonProcessingException e) {
            return call.failure("工具已执行，但结果无法转换为 JSON，请勿自动重试");
        }
    }
}
