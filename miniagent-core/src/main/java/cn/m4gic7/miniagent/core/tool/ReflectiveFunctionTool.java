package cn.m4gic7.miniagent.core.tool;

import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;

/** 将一个注解方法适配为普通工具；仅在注册时解析签名，调用时按形参顺序绑定参数。 */
final class ReflectiveFunctionTool implements Tool<Object> {
    /** 禁止将小数截断成订单号等整数，或将枚举按序号绑定。 */
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();

    /** 注册时传入的业务实例，保留其构造器注入的依赖。 */
    private final Object target;
    /** 仅允许调用注册时显式标注的公开方法。 */
    private final Method method;
    /** 与形参位置对应的参数声明，null 位置由应用注入 ToolContext。 */
    private final ToolParam[] params;
    /** 参数的完整 Java 类型，包含集合元素等泛型信息。 */
    private final JavaType[] types;
    /** 只包含模型可见参数的工具定义。 */
    private final ToolSchema schema;

    ReflectiveFunctionTool(Object target, Method method) {
        this.target = target;
        this.method = method;
        var tool = method.getAnnotation(cn.m4gic7.miniagent.core.tool.annotation.Tool.class);
        String name = tool.name().isEmpty() ? method.getName() : tool.name();
        if (CompletionStage.class.isAssignableFrom(method.getReturnType())
                || Future.class.isAssignableFrom(method.getReturnType()) || !method.trySetAccessible()) {
            throw new IllegalArgumentException("需要可访问的同步工具方法：" + name);
        }
        Parameter[] arguments = method.getParameters();
        params = new ToolParam[arguments.length];
        types = new JavaType[arguments.length];
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        boolean hasContext = false;
        for (int i = 0; i < arguments.length; i++) {
            Parameter argument = arguments[i];
            ToolParam param = argument.getAnnotation(ToolParam.class);
            // ToolContext 不进入 schema：身份由应用提供，不接受模型声明的身份。
            if (argument.getType() == ToolContext.class) {
                if (param != null || hasContext) {
                    throw new IllegalArgumentException(name + " 只能声明一个不带 @ToolParam 的 ToolContext");
                }
                hasContext = true;
                continue;
            }
            if (param == null || param.name().isBlank() || properties.containsKey(param.name())) {
                throw new IllegalArgumentException(name + " 的第 " + (i + 1) + " 个参数需要唯一的 @ToolParam 名称");
            }
            if (param.required()) {
                required.add(param.name());
            } else if (argument.getType().isPrimitive()) {
                throw new IllegalArgumentException(name + " 的可选参数 " + param.name() + " 不能使用基本类型");
            }
            params[i] = param;
            types[i] = MAPPER.constructType(argument.getParameterizedType());
            Map<String, Object> property = new LinkedHashMap<>(ToolSchemaGenerator.describe(types[i], MAPPER));
            if (!param.description().isEmpty()) {
                property.put("description", param.description());
            }
            properties.put(param.name(), Map.copyOf(property));
        }
        schema = new ToolSchema(name, tool.description(), Map.of("type", "object",
                "properties", Map.copyOf(properties), "required", List.copyOf(required), "additionalProperties", false));
    }

    @Override
    public ToolSchema schema() {
        return schema;
    }

    @Override
    public Object execute(Map<String, Object> input, ToolContext context) throws Exception {
        Object[] args = new Object[params.length];
        int supplied = 0;
        for (int i = 0; i < params.length; i++) {
            ToolParam param = params[i];
            if (param == null) {
                args[i] = context;
                continue;
            }
            if (input.containsKey(param.name())) {
                supplied++;
            }
            Object value = input.get(param.name());
            if (value == null && param.required()) {
                throw new IllegalArgumentException("缺少必填参数：" + param.name());
            }
            args[i] = MAPPER.convertValue(value, types[i]);
        }
        // 所有已声明字段都已检查；多出来的字段说明模型传了不受支持的参数。
        if (supplied != input.size()) {
            throw new IllegalArgumentException("存在未声明的工具参数");
        }
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            // 解开反射包装，确保中断和取消仍能被 Toolkit 正确识别。
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }
}
