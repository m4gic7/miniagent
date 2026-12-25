package cn.m4gic7.miniagent.core.tool.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 标记由模型提供的参数。ToolContext 由应用注入，不应添加此注解。 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface ToolParam {
    /** 参数在模型请求中的字段名，显式指定后无需编译器保留 Java 形参名。 */
    String name();

    /** 参数含义、单位或示例，供模型生成调用参数时参考。 */
    String description() default "";

    /** 默认必填；可选参数缺省时传入 null，因此不能使用基本类型。 */
    boolean required() default true;
}
