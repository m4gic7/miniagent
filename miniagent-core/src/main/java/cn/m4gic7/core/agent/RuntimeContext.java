package cn.m4gic7.core.agent;

import cn.m4gic7.core.state.AgentState;
import cn.m4gic7.core.state.AgentStateStore;
import cn.m4gic7.core.tool.ToolContext;

/** 一次 Agent 调用的不可变身份信息。消息历史保存在 AgentState 中，不随上下文传给工具。 */
public final class RuntimeContext {
    /** 当前调用的身份视图，供状态加载和本轮所有工具调用共用。 */
    private final ToolContext toolContext;

    /**
     * @param userId 应用确认的用户标识，不从模型参数中读取，不能为空白
     * @param sessionId 同一用户下的会话标识，多轮对话使用相同标识，不能为空白
     */
    public RuntimeContext(String userId, String sessionId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId must not be blank");
        }
        this.toolContext = new ToolContext(userId, sessionId);
    }

    public String getUserId() {
        return toolContext.getUserId();
    }

    public String getSessionId() {
        return toolContext.getSessionId();
    }

    /** 作为 Toolkit.execute 的第二个参数传入，不需要重新组装用户和会话标识。 */
    public ToolContext getToolContext() {
        return toolContext;
    }

    /** 加载本次调用的会话工作副本。首次调用返回空状态，只有显式调用 store.save 才写入存储。 */
    public AgentState loadOrCreateState(AgentStateStore store) {
        return store.load(getUserId(), getSessionId())
                .orElseGet(() -> new AgentState(getUserId(), getSessionId()));
    }
}
