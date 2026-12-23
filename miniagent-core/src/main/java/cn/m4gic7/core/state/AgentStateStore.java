package cn.m4gic7.core.state;

import java.util.Optional;

/** 按用户和会话共同定位消息历史。调用方负责将同一会话的加载、修改和保存串行化。 */
public interface AgentStateStore {
    /** 加载独立的工作副本；会话不存在时返回空，不自动创建。 */
    Optional<AgentState> load(String userId, String sessionId);

    /** 保存当前消息列表的快照，替换同一会话的上次快照。 */
    void save(AgentState state);

    /** 删除指定会话，不存在时不做任何操作。 */
    void delete(String userId, String sessionId);
}
