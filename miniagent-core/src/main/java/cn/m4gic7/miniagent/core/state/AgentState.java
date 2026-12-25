package cn.m4gic7.miniagent.core.state;

import cn.m4gic7.miniagent.core.message.Msg;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 单个会话的工作状态，由一次调用独占修改。同一会话的多轮调用应串行执行。 */
public final class AgentState {
    /** 应用提供的用户标识，用于隔离不同用户的同名会话。 */
    private final String userId;

    /** 用户内唯一的对话标识，同一用户可同时拥有多个会话。 */
    private final String sessionId;

    /** 按发生顺序保存用户输入、助手回复、工具调用和工具结果。 */
    private final List<Msg> context = new ArrayList<>();

    public AgentState(String userId, String sessionId) {
        this.userId = requireId(userId, "userId");
        this.sessionId = requireId(sessionId, "sessionId");
    }

    static String requireId(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    public String getUserId() {
        return userId;
    }

    public String getSessionId() {
        return sessionId;
    }

    /** 追加一条消息；工具请求和对应结果应保留原始调用编号。 */
    public void addMessage(Msg message) {
        context.add(Objects.requireNonNull(message, "message"));
    }

    /** 返回可直接传入 ChatRequest 的只读列表快照。消息内嵌的工具参数应视为只读。 */
    public List<Msg> getContext() {
        return List.copyOf(context);
    }

    /** 仅清空当前工作副本的消息，保存后才会覆盖存储中的历史。 */
    public void clear() {
        context.clear();
    }
}
