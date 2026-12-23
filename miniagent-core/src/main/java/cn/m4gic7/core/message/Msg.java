package cn.m4gic7.core.message;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** 一条对话消息。role 是模型看到的角色，name 用于区分同一角色下的不同发送者。 */
public final class Msg {
    private final MsgRole role;
    private final String name;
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

    public MsgRole getRole() {
        return role;
    }

    public String getName() {
        return name;
    }

    public List<ContentBlock> getContent() {
        return content;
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

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof Msg)) {
            return false;
        }
        Msg other = (Msg) obj;
        return role == other.role
                && name.equals(other.name)
                && content.equals(other.content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(role, name, content);
    }
}
