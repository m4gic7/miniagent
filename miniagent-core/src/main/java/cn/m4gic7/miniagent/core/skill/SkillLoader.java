package cn.m4gic7.miniagent.core.skill;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** 按目录顺序扫描本地技能，校验元数据并构建快照。 */
public final class SkillLoader {
    private SkillLoader() {}

    /** 匹配独占一行的三个短横线，用前两处分隔符提取 YAML 元数据。 */
    private static final Pattern DELIMITER = Pattern.compile("(?m)^---[ \\t]*(?:\\R|\\z)");
    /** 技能名格式，允许小写字母和数字组成的片段以单个短横线连接。 */
    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    /** 解析技能元数据的 YAML 读取器，拒绝重复键和多余的顶层内容。 */
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    /** 读取根目录下各子目录的 SKILL.md；无技能文件的目录和符号链接不参与发现。 */
    public static SkillCatalog load(Path root) throws IOException {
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
}
