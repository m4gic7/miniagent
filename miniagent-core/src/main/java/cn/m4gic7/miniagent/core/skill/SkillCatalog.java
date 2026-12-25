package cn.m4gic7.miniagent.core.skill;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.ContentBlock;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.TextBlock;
import cn.m4gic7.miniagent.core.middleware.Middleware;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.annotation.Tool;
import cn.m4gic7.miniagent.core.tool.annotation.ToolParam;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** 本地技能目录的只读快照：每次模型请求只附加目录，正文通过工具按名称获取。 */
public final class SkillCatalog implements Middleware {
    private static final String LOAD_SKILL = "load_skill";
    private static final Pattern DELIMITER = Pattern.compile("(?m)^---[ \\t]*(?:\\R|\\z)");
    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    // 描述用于生成技能目录；正文在扫描时已读入内存，但只在模型请求加载时返回。
    private record Skill(String description, String body, Path root) {}

    private final Map<String, Skill> skills;

    private SkillCatalog(Map<String, Skill> skills) {
        this.skills = Collections.unmodifiableMap(new LinkedHashMap<>(skills));
    }

    /** 读取根目录下各子目录的 SKILL.md；无技能文件的目录和符号链接不参与发现。 */
    public static SkillCatalog fromDirectory(Path root) throws IOException {
        Map<String, Skill> skills = new LinkedHashMap<>();
        List<Path> directories;
        try (var entries = Files.list(root)) {
            directories = entries.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted().toList();
        }
        // 只扫描一级子目录。排序让提示词中的技能顺序不依赖文件系统的遍历顺序。
        for (Path directory : directories) {
            Path file = directory.resolve("SKILL.md");
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
            // 只用前两个分隔符切分，保留 Markdown 正文中的水平分隔线。
            String[] sections = DELIMITER.split(Files.readString(file), 3);
            if (sections.length != 3 || !sections[0].isEmpty() || sections[2].isBlank()) {
                throw new IOException("技能必须包含 YAML front matter 和正文：" + file);
            }
            JsonNode metadata;
            try {
                metadata = YAML.readTree(sections[1]);
            } catch (IOException e) {
                throw new IOException("技能元数据无效：" + file, e);
            }
            String name = requiredText(metadata, "name", file);
            String description = requiredText(metadata, "description", file);
            if (name.length() > 64 || !NAME.matcher(name).matches()) {
                throw new IOException("技能名称无效：" + file);
            }
            // 以 YAML 声明的名称为索引；不让目录顺序决定同名技能的覆盖结果。
            if (skills.putIfAbsent(name, new Skill(description, sections[2], directory.toRealPath())) != null) {
                throw new IOException("重复的技能名称 " + name + "：" + file);
            }
        }
        return new SkillCatalog(skills);
    }

    private static String requiredText(JsonNode metadata, String field, Path file) throws IOException {
        JsonNode value = metadata == null ? null : metadata.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IOException("技能元数据必须包含非空的 " + field + "：" + file);
        }
        return value.textValue();
    }

    /** 在构建 Agent 前向其 Toolkit 注册加载工具；空目录不注册工具。 */
    public void registerTools(Toolkit toolkit) {
        if (!skills.isEmpty()) toolkit.registerTool(this);
    }

    /** 按登记名称返回缓存中的正文，不访问磁盘，也不读取附件或执行脚本。 */
    @Tool(name = LOAD_SKILL, description = "按可用技能目录中的名称加载完整技能指令")
    public String loadSkill(@ToolParam(name = "name", description = "技能目录中的准确名称") String name) {
        Skill skill = skills.get(name);
        if (skill == null) throw new IllegalArgumentException("未知技能");
        return skill.body();
    }

    /** 只读取技能 references/ 下的 UTF-8 文本，不加载或执行脚本。 */
    @Tool(name = "read_skill_resource", description = "读取已登记技能 references/ 下的文本资料")
    public String readResource(@ToolParam(name = "name") String name,
            @ToolParam(name = "path", description = "技能内相对路径，如 references/guide.md") String path)
            throws IOException {
        Skill skill = skills.get(name);
        Path relative = Path.of(path);
        if (skill == null || relative.getRoot() != null || relative.getNameCount() < 2
                || !relative.getName(0).toString().equals("references")) {
            throw new IOException("无可用的技能参考资料");
        }
        Path file = skill.root();
        for (Path part : relative) {
            if (part.toString().equals(".") || part.toString().equals("..")) {
                throw new IOException("参考资料路径不能包含 . 或 ..");
            }
            file = file.resolve(part);
            if (Files.isSymbolicLink(file)) throw new IOException("参考资料不支持符号链接");
        }
        Path real = file.toRealPath();
        if (!real.startsWith(skill.root().resolve("references")) || !Files.isRegularFile(real)) {
            throw new IOException("无可用的技能参考资料");
        }
        return Files.readString(real);
    }

    @Override
    public ChatRequest beforeModel(ChatRequest request, RuntimeContext context) {
        // 没有可用的加载工具时不展示目录，避免引导模型发出无法处理的调用。
        if (skills.isEmpty() || request.getTools().stream().noneMatch(tool -> LOAD_SKILL.equals(tool.getName()))) {
            return request;
        }
        StringBuilder catalog = new StringBuilder("可用技能（相关时调用 load_skill 读取指令）：");
        if (request.getTools().stream().anyMatch(tool -> "read_skill_resource".equals(tool.getName()))) {
            catalog.append(" 如指令引用 references/ 下的资料，调用 read_skill_resource。");
        }
        skills.forEach((name, skill) -> catalog.append("\n- ").append(name).append(": ")
                .append(skill.description().replaceAll("\\s*\\R\\s*", " ")));
        // 只修改本次模型请求。目录不写入会话；加载成功的正文仍走普通工具结果。
        List<Msg> messages = new ArrayList<>(request.getMessages());
        Msg first = messages.getFirst();
        if (first.getRole() == MsgRole.SYSTEM) {
            List<ContentBlock> content = new ArrayList<>(first.getContent());
            content.add(new TextBlock(catalog.toString()));
            messages.set(0, new Msg(MsgRole.SYSTEM, first.getName(), content));
        } else {
            messages.addFirst(Msg.system(catalog.toString()));
        }
        return new ChatRequest(messages, request.getTools(), request.getOptions());
    }
}
