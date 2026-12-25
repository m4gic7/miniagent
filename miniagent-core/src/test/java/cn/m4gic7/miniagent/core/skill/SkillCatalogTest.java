package cn.m4gic7.miniagent.core.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.m4gic7.miniagent.core.agent.Agent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SkillCatalogTest {
    @Test
    void publishesCatalogAndLoadsBodyOnDemand() throws Exception {
        Path root = Files.createTempDirectory("skills");
        Path skill = Files.createDirectories(root.resolve("release-notes"));
        Files.writeString(skill.resolve("SKILL.md"), "---\nname: release-notes\ndescription: 生成发布说明\n---\n请按版本和变更类型组织发布说明。\n");
        SkillCatalog catalog = SkillCatalog.fromDirectory(root);
        Toolkit toolkit = new Toolkit();
        catalog.registerTools(toolkit);
        AtomicInteger round = new AtomicInteger();
        Agent agent = cn.m4gic7.miniagent.core.agent.ReActAgent.builder().toolkit(toolkit).middleware(catalog)
                .model(request -> {
                    int current = round.incrementAndGet();
                    if (current == 1) {
                        assertTrue(request.getMessages().getFirst().getTextContent().contains("release-notes"));
                        assertTrue(request.getMessages().getFirst().getTextContent().contains("生成发布说明"));
                        assertTrue(!request.getMessages().getFirst().getTextContent().contains("按版本和变更类型"));
                        return reply(Msg.assistant(new ToolUseBlock("load-1", "load_skill", Map.of("name", "release-notes"))));
                    }
                    ToolResultBlock result = request.getMessages().getLast().getContentBlocks(ToolResultBlock.class).getFirst();
                    assertEquals("请按版本和变更类型组织发布说明。\n", result.getOutput());
                    return reply(Msg.assistant("已加载"));
                }).build();
        assertEquals(Msg.assistant("已加载"), agent.callBlocking(Msg.user("写发布说明"), new RuntimeContext("u", "s")));
    }

    @Test
    void ignoresDirectoryWithoutSkillFile() throws Exception {
        Path root = Files.createTempDirectory("skills");
        Files.createDirectories(root.resolve("empty"));
        SkillCatalog catalog = SkillCatalog.fromDirectory(root);
        Toolkit toolkit = new Toolkit();
        catalog.registerTools(toolkit);
        assertTrue(toolkit.getSchemas().isEmpty());
    }

    @Test
    void rejectsInvalidMetadataAndDuplicateNames(@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        Path first = Files.createDirectory(root.resolve("first")).resolve("SKILL.md");
        Files.writeString(first, "---\nname: valid\n---\nInstructions\n");
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> SkillCatalog.fromDirectory(root));
        String valid = "---\nname: valid\ndescription: Test skill\n---\nInstructions\n";
        Files.writeString(first, valid);
        Path second = Files.createDirectory(root.resolve("second")).resolve("SKILL.md");
        Files.writeString(second, valid);
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> SkillCatalog.fromDirectory(root));
    }

    @Test
    void refusesUnknownSkillNames(@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        Path skill = Files.createDirectory(root.resolve("example"));
        Files.writeString(skill.resolve("SKILL.md"), "---\nname: example\ndescription: Example\n---\nInstructions\n");
        Toolkit toolkit = new Toolkit();
        SkillCatalog.fromDirectory(root).registerTools(toolkit);
        ToolResultBlock result = toolkit.execute(new ToolUseBlock("bad", "load_skill", Map.of("name", "../example")));
        assertTrue(result.isError());
        assertEquals("bad", result.getCallId());
    }

    private static ChatResponse reply(Msg message) {
        return new ChatResponse(message, null, "stop");
    }
}
