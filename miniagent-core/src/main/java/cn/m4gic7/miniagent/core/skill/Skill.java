package cn.m4gic7.miniagent.core.skill;

import java.nio.file.Path;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 正文在扫描时读入内存，参考资料按需从技能根目录读取。 */
@Getter
@RequiredArgsConstructor
final class Skill {
    /** 展示给模型的技能用途说明，来自 SKILL.md 的 description 字段。 */
    private final String description;
    /** 去除 YAML 元数据后的 Markdown 指令正文，按需返回给模型。 */
    private final String body;
    /** 包含 SKILL.md 的技能目录真实路径，用于定位其 references 子目录。 */
    private final Path root;
}
