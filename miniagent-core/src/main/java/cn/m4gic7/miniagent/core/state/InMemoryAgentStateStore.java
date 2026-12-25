package cn.m4gic7.miniagent.core.state;

import cn.m4gic7.miniagent.core.message.Msg;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 进程内存储，不写磁盘。不同会话可并发访问，同一会话以最后一次保存为准。 */
public final class InMemoryAgentStateStore implements AgentStateStore {
    /** 键为不可变的用户与会话标识对，值为上次保存的只读消息列表。 */
    private final Map<Map.Entry<String, String>, List<Msg>> histories = new ConcurrentHashMap<>();

    @Override
    public Optional<AgentState> load(String userId, String sessionId) {
        List<Msg> history = histories.get(key(userId, sessionId));
        if (history == null) {
            return Optional.empty();
        }
        // 使用新的状态对象承接本轮修改，原快照在显式保存之前保持不变。
        AgentState state = new AgentState(userId, sessionId);
        history.forEach(state::addMessage);
        return Optional.of(state);
    }

    @Override
    public void save(AgentState state) {
        histories.put(key(state.getUserId(), state.getSessionId()), state.getContext());
    }

    @Override
    public void delete(String userId, String sessionId) {
        histories.remove(key(userId, sessionId));
    }

    /** 分开比较两个标识，避免拼接字符串时因分隔符产生冲突。 */
    private static Map.Entry<String, String> key(String userId, String sessionId) {
        return Map.entry(AgentState.requireId(userId, "userId"), AgentState.requireId(sessionId, "sessionId"));
    }
}
