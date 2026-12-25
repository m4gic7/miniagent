package cn.m4gic7.miniagent.core.tool;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 按 Jackson 实际绑定的 Java 类型生成模型可见的参数结构。 */
final class ToolSchemaGenerator {
    private ToolSchemaGenerator() {}

    static Map<String, Object> describe(JavaType type, ObjectMapper mapper) {
        return describe(type, mapper, new HashSet<>());
    }

    private static Map<String, Object> describe(JavaType type, ObjectMapper mapper, Set<Class<?>> path) {
        Class<?> raw = type.getRawClass();
        if (raw == String.class) return Map.of("type", "string");
        if (raw == boolean.class || raw == Boolean.class) return Map.of("type", "boolean");
        if (raw == int.class || raw == Integer.class || raw == long.class || raw == Long.class
                || raw == short.class || raw == Short.class || raw == byte.class || raw == Byte.class
                || raw == BigInteger.class) return Map.of("type", "integer");
        if (raw == double.class || raw == Double.class || raw == float.class || raw == Float.class
                || raw == BigDecimal.class) return Map.of("type", "number");
        if (raw.isEnum()) {
            List<String> names = Arrays.stream(raw.getEnumConstants()).map(v -> ((Enum<?>) v).name()).toList();
            return Map.of("type", "string", "enum", names);
        }
        if (raw == Object.class) return Map.of();
        if (type.isCollectionLikeType() || type.isArrayType()) {
            return Map.of("type", "array", "items", describe(type.getContentType(), mapper, path));
        }
        if (type.isMapLikeType()) {
            return Map.of("type", "object", "additionalProperties", describe(type.getContentType(), mapper, path));
        }
        // 不把框架上下文或递归对象作为模型入参展开。
        if (raw == ToolContext.class || !path.add(raw)) {
            throw new IllegalArgumentException("不支持的工具参数类型：" + type);
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        for (var field : mapper.getDeserializationConfig().introspect(type).findProperties()) {
            if (!field.couldDeserialize()) continue;
            fields.put(field.getName(), describe(field.getPrimaryType(), mapper, path));
            if (field.isRequired()) required.add(field.getName());
        }
        path.remove(raw);
        if (fields.isEmpty()) throw new IllegalArgumentException("没有可绑定的属性：" + type);
        return Map.of("type", "object", "properties", Map.copyOf(fields),
                "required", List.copyOf(required), "additionalProperties", false);
    }
}
