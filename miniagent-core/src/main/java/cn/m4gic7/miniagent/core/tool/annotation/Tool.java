package cn.m4gic7.miniagent.core.tool.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 将公开的同步 Java 方法暴露为模型可调用的工具。 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Tool {
    /** 工具注册名，留空时使用 Java 方法名。 */
    String name() default "";

    /** 向模型说明工具的用途、适用场景及返回内容。 */
    String description() default "";
}
