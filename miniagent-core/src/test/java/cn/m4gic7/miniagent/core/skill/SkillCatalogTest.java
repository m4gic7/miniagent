package cn.m4gic7.miniagent.core.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.m4gic7.miniagent.core.agent.Agent;
import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillCatalogTest {
    @Test
    void publishesCatalogAndLoadsBodyOnDemand(@TempDir Path root) throws Exception {
        Path skill = Files.createDirectories(root.resolve("release-notes"));
        Files.writeString(skill.resolve("SKILL.md"), "---\nname: release-notes\ndescription: 生成发布说明\n---\n请按版本和变更类型组织发布说明。\n");
        SkillCatalog catalog = SkillLoader.load(root);
        Toolkit toolkit = new Toolkit();
        new SkillTools(catalog).registerTo(toolkit);
        AtomicInteger round = new AtomicInteger();
        Agent agent = ReActAgent.builder().toolkit(toolkit)
                .middleware(new SkillMiddleware(catalog))
                .model(request -> {
                    int current = round.incrementAndGet();
                    if (current == 1) {
                        assertTrue(request.getMessages().getFirst().getTextContent().contains("release-notes"));
                        assertTrue(request.getMessages().getFirst().getTextContent().contains("生成发布说明"));
                        assertFalse(request.getMessages().getFirst().getTextContent().contains("按版本和变更类型"));
                        return reply(Msg.assistant(new ToolUseBlock("load-1", "load_skill", Map.of("name", "release-notes"))));
                    }
                    ToolResultBlock result = request.getMessages().getLast().getContentBlocks(ToolResultBlock.class).getFirst();
                    assertEquals("请按版本和变更类型组织发布说明。\n", result.getOutput());
                    return reply(Msg.assistant("已加载"));
                }).build();
        assertEquals(Msg.assistant("已加载"), agent.callBlocking(Msg.user("写发布说明"), new RuntimeContext("u", "s")));
    }

    @Test
    void ignoresDirectoryWithoutSkillFile(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("empty"));
        SkillCatalog catalog = SkillLoader.load(root);
        Toolkit toolkit = new Toolkit();
        new SkillTools(catalog).registerTo(toolkit);
        assertTrue(toolkit.getSchemas().isEmpty());
    }

    @Test
    void rejectsInvalidMetadataAndDuplicateNames(@TempDir Path root) throws Exception {
        Path first = Files.createDirectory(root.resolve("first")).resolve("SKILL.md");
        Files.writeString(first, "---\nname: valid\n---\nInstructions\n");
        assertThrows(IOException.class,
                () -> SkillLoader.load(root));
        String valid = "---\nname: valid\ndescription: Test skill\n---\nInstructions\n";
        Files.writeString(first, valid);
        Path second = Files.createDirectory(root.resolve("second")).resolve("SKILL.md");
        Files.writeString(second, valid);
        assertThrows(IOException.class,
                () -> SkillLoader.load(root));
    }

    @Test
    void refusesUnknownSkillNames(@TempDir Path root) throws Exception {
        Path skill = Files.createDirectory(root.resolve("example"));
        Files.writeString(skill.resolve("SKILL.md"), "---\nname: example\ndescription: Example\n---\nInstructions\n");
        Toolkit toolkit = new Toolkit();
        new SkillTools(SkillLoader.load(root)).registerTo(toolkit);
        ToolResultBlock result = toolkit.execute(new ToolUseBlock("bad", "load_skill", Map.of("name", "../example")));
        assertTrue(result.isError());
        assertEquals("bad", result.getCallId());
    }

    @Test
    void keepsScanOrderAndCachesBodiesButReadsReferencesOnDemand(@TempDir Path root) throws Exception {
        Path second = Files.createDirectory(root.resolve("b"));
        Files.writeString(second.resolve("SKILL.md"), "---\nname: alpha\ndescription: A\n---\nSecond");
        Path first = Files.createDirectory(root.resolve("a"));
        Path file = first.resolve("SKILL.md");
        Files.writeString(file, "---\nname: beta\ndescription: B\n---\nFirst\n---\nMore");
        SkillCatalog catalog = SkillLoader.load(root);
        assertEquals(List.of("beta", "alpha"), catalog.names());

        Files.delete(file);
        SkillTools tools = new SkillTools(catalog);
        assertEquals("First\n---\nMore", tools.loadSkill("beta"));
        Path guide = Files.createDirectory(first.resolve("references")).resolve("guide.md");
        Files.writeString(guide, "参考资料");
        assertEquals("参考资料", tools.readResource("beta", "references/guide.md"));
    }

    @Test
    void middlewareRequiresLoadToolAndPreservesOriginalPrompt(@TempDir Path root) throws Exception {
        Path file = Files.createDirectory(root.resolve("example")).resolve("SKILL.md");
        Files.writeString(file, "---\nname: example\ndescription: Example\n---\nHidden body");
        SkillCatalog catalog = SkillLoader.load(root);
        SkillMiddleware middleware = new SkillMiddleware(catalog);
        RuntimeContext context = new RuntimeContext("u", "s");
        List<Msg> messages = List.of(Msg.system("原始提示"), Msg.user("问题"));
        ChatRequest noTools = new ChatRequest(messages);
        assertSame(noTools, middleware.beforeModel(noTools, context));

        Toolkit toolkit = new Toolkit();
        new SkillTools(catalog).registerTo(toolkit);
        var loadOnly = toolkit.getSchemas().stream().filter(t -> t.getName().equals("load_skill")).toList();
        var request = new ChatRequest(messages, loadOnly, noTools.getOptions());
        var prepared = middleware.beforeModel(request, context);
        String prompt = prepared.getMessages().getFirst().getTextContent();
        assertTrue(prompt.startsWith("原始提示"));
        assertTrue(prompt.contains("example: Example"));
        assertFalse(prompt.contains("read_skill_resource"));
        assertFalse(prompt.contains("Hidden body"));
        assertEquals(messages, request.getMessages());
        assertEquals("原始提示", request.getMessages().getFirst().getTextContent());
    }

    private static ChatResponse reply(Msg message) {
        return new ChatResponse(message, null, "stop");
    }
}
