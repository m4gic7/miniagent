package cn.m4gic7.miniagent.core.message;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import lombok.Data;
import lombok.ToString;

/** 一条对话消息。role 是模型看到的角色，name 用于区分同一角色下的不同发送者。 */
@Data
public final class Msg {
    /** 消息来源角色，决定允许包含的内容块类型。 */
    private final MsgRole role;
    /** 发送者名称，工具结果消息使用对应工具的注册名。 */
    private final String name;
    /** 按原始顺序保存的只读内容块列表，可包含文本、工具请求或工具结果。 */
    @ToString.Exclude
    private final List<ContentBlock> content;

    public Msg(MsgRole role, String name, List<ContentBlock> content) {
        Objects.requireNonNull(role, "role");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        content = List.copyOf(content);
        if (content.isEmpty()) {
            throw new IllegalArgumentException("message must contain at least one block");
        }
        for (ContentBlock block : content) {
            boolean allowed;
            if (role == MsgRole.ASSISTANT) {
                allowed = block instanceof TextBlock || block instanceof ToolUseBlock;
            } else if (role == MsgRole.TOOL) {
                allowed = block instanceof ToolResultBlock;
            } else {
                allowed = block instanceof TextBlock;
            }
            if (!allowed) {
                throw new IllegalArgumentException(role + " cannot contain " + block.getClass().getSimpleName());
            }
        }
        this.role = role;
        this.name = name;
        this.content = content;
    }

    public static Msg system(String text) {
        return new Msg(MsgRole.SYSTEM, "system", List.of(new TextBlock(text)));
    }

    public static Msg user(String text) {
        return new Msg(MsgRole.USER, "user", List.of(new TextBlock(text)));
    }

    public static Msg assistant(String text) {
        return assistant(new TextBlock(text));
    }

    public static Msg assistant(ContentBlock... blocks) {
        return new Msg(MsgRole.ASSISTANT, "assistant", List.of(blocks));
    }

    public static Msg tool(ToolResultBlock result) {
        return new Msg(MsgRole.TOOL, result.getName(), List.of(result));
    }

    public <T extends ContentBlock> List<T> getContentBlocks(Class<T> type) {
        List<T> matches = new ArrayList<>();
        for (ContentBlock block : content) {
            if (type.isInstance(block)) {
                matches.add(type.cast(block));
            }
        }
        return List.copyOf(matches);
    }

    /** 只拼接正文，不把工具参数或执行结果混入用户可见的回答。 */
    public String getTextContent() {
        StringJoiner text = new StringJoiner("\n");
        for (ContentBlock block : content) {
            if (block instanceof TextBlock) {
                text.add(((TextBlock) block).getText());
            }
        }
        return text.toString();
    }
}
