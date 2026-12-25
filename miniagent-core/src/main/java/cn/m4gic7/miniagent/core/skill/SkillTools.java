package cn.m4gic7.miniagent.core.skill;

import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** 将同一份技能快照提供给模型按需查询。 */
public final class SkillTools {
    /** 向模型公开的技能正文加载工具名。 */
    static final String LOAD_SKILL = "load_skill";
    /** 向模型公开的技能参考资料读取工具名。 */
    static final String READ_RESOURCE = "read_skill_resource";

    /** 工具查询的技能快照，提供正文及参考资料的根目录。 */
    private final SkillCatalog skills;

    public SkillTools(SkillCatalog skills) {
        this.skills = Objects.requireNonNull(skills, "skills");
    }

    /** 在构建 Agent 前向其 Toolkit 注册加载工具；空目录不注册工具。 */
    public void registerTo(Toolkit toolkit) {
        if (!skills.isEmpty()) toolkit.registerTool(this);
    }

    /** 按登记名称返回缓存中的正文，不访问磁盘，也不读取附件或执行脚本。 */
    @Tool(name = LOAD_SKILL, description = "按可用技能目录中的名称加载完整技能指令")
    public String loadSkill(@ToolParam(name = "name", description = "技能目录中的准确名称") String name) {
        Skill skill = skills.get(name);
        if (skill == null) throw new IllegalArgumentException("未知技能");
        return skill.getBody();
    }

    /** 只读取技能 references/ 下的 UTF-8 文本，不加载或执行脚本。 */
    @Tool(name = READ_RESOURCE, description = "读取已登记技能 references/ 下的文本资料")
    public String readResource(@ToolParam(name = "name") String name,
            @ToolParam(name = "path", description = "技能内相对路径，如 references/guide.md") String path)
            throws IOException {
        Skill skill = skills.get(name);
        Path relative = Path.of(path);
        if (skill == null || relative.getRoot() != null || relative.getNameCount() < 2
                || !relative.getName(0).toString().equals("references")) {
            throw new IOException("无可用的技能参考资料");
        }
        Path file = skill.getRoot();
        for (Path part : relative) {
            if (part.toString().equals(".") || part.toString().equals("..")) {
                throw new IOException("参考资料路径不能包含 . 或 ..");
            }
            file = file.resolve(part);
            if (Files.isSymbolicLink(file)) throw new IOException("参考资料不支持符号链接");
        }
        Path real = file.toRealPath();
        if (!real.startsWith(skill.getRoot().resolve("references")) || !Files.isRegularFile(real)) {
            throw new IOException("无可用的技能参考资料");
        }
        return Files.readString(real);
    }
}
