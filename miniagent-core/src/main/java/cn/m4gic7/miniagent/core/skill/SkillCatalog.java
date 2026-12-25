package cn.m4gic7.miniagent.core.skill;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 按名称索引的只读技能快照，保留加载顺序。 */
public final class SkillCatalog {
    /** 按 YAML 声明的技能名称索引的只读映射，迭代顺序与加载顺序一致。 */
    private final Map<String, Skill> skills;

    SkillCatalog(Map<String, Skill> skills) {
        this.skills = Collections.unmodifiableMap(new LinkedHashMap<>(skills));
    }

    public boolean isEmpty() {
        return skills.isEmpty();
    }

    public List<String> names() {
        return List.copyOf(skills.keySet());
    }

    Skill get(String name) {
        return skills.get(name);
    }
}
