package cn.m4gic7.miniagent.core.compress;

import cn.m4gic7.miniagent.core.message.Msg;
import java.util.List;

/** 只返回替换旧历史的候选消息，不修改会话。实现可被多个会话并发调用。 */
@FunctionalInterface
public interface ContextCompressor {
    /** 返回替换旧历史的消息列表；无需改动时返回原历史，空列表表示舍弃全部旧历史。 */
    List<Msg> compress(CompressionContext context) throws InterruptedException;

    /** 返回 false 时跳过本级，后续算法仍可执行。 */
    default boolean supports(CompressionContext context) {
        return true;
    }
}
