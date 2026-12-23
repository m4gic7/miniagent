package cn.m4gic7.core.tool;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 提供给模型的工具定义，不包含工具的执行逻辑。 */
public final class ToolSchema {
    /** 调用工具时使用的名称，不能留空，须与注册时的名称一致。 */
    private final String name;

    /** 供模型判断何时使用此工具的说明，应描述工具用途和适用场景。 */
    private final String description;

    /** 工具入参的 JSON Schema，描述参数类型和必填项，不是本次调用的实际参数。仅复制顶层，嵌套值应保持只读。 */
    private final Map<String, Object> parameters;

    public ToolSchema(String name, String description, Map<String, Object> parameters) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        this.name = name;
        this.description = Objects.requireNonNull(description, "description");
        this.parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof ToolSchema other
                && name.equals(other.name)
                && description.equals(other.description)
                && parameters.equals(other.parameters);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, description, parameters);
    }
}
