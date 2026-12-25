package cn.m4gic7.miniagent.core.skill;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.ContentBlock;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.TextBlock;
import cn.m4gic7.miniagent.core.middleware.Middleware;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import java.util.ArrayList;
import java.util.List;

/** 仅向有加载工具的模型请求注入技能名称与描述，不暴露正文。 */
public final class SkillMiddleware implements Middleware {
    /** 预先拼好的技能名称和描述列表，注入系统提示时不包含技能正文。 */
    private final String entries;

    public SkillMiddleware(SkillCatalog skills) {
        StringBuilder lines = new StringBuilder();
        for (String name : skills.names()) {
            lines.append("\n- ").append(name).append(": ")
                    .append(skills.get(name).getDescription().replaceAll("\\s*\\R\\s*", " "));
        }
        entries = lines.toString();
    }

    @Override
    public ChatRequest beforeModel(ChatRequest request, RuntimeContext context) {
        // 没有可用的加载工具时不展示目录，避免引导模型发出无法处理的调用。
        if (entries.isEmpty() || request.getTools().stream().noneMatch(tool -> SkillTools.LOAD_SKILL.equals(tool.getName()))) {
            return request;
        }
        StringBuilder catalog = new StringBuilder("可用技能（相关时调用 load_skill 读取指令）：");
        if (request.getTools().stream().anyMatch(tool -> SkillTools.READ_RESOURCE.equals(tool.getName()))) {
            catalog.append(" 如指令引用 references/ 下的资料，调用 read_skill_resource。");
        }
        catalog.append(entries);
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
