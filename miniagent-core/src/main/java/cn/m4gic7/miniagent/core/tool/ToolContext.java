package cn.m4gic7.miniagent.core.tool;

/** 应用为本次工具调用提供的身份信息，不从模型生成的参数中提取。 */
public final class ToolContext {
    /** 无用户和会话信息，仅适用于不依赖身份的工具。 */
    public static final ToolContext EMPTY = new ToolContext(null, null);

    /** 当前用户标识，未提供时为 null。需要登录的工具应拒绝匿名调用。 */
    private final String userId;

    /** 当前对话的会话标识，用于区分同一用户的不同对话；未提供时为 null。 */
    private final String sessionId;

    public ToolContext(String userId, String sessionId) {
        this.userId = userId;
        this.sessionId = sessionId;
    }

    public String getUserId() {
        return userId;
    }

    public String getSessionId() {
        return sessionId;
    }
}
