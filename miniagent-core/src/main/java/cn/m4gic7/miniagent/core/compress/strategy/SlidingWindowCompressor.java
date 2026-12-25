package cn.m4gic7.miniagent.core.compress.strategy;

import cn.m4gic7.miniagent.core.compress.CompressionContext;
import cn.m4gic7.miniagent.core.compress.ContextCompressor;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 按完整用户轮次二分查找能放进目标预算的最长后缀，绝不从工具批次中间切开。 */
public final class SlidingWindowCompressor implements ContextCompressor {
    @Override
    public List<Msg> compress(CompressionContext context) {
        List<Msg> history = context.history();
        List<Integer> starts = new ArrayList<>();
        // 保留全部历史已超目标，只需检查从下一轮开始的后缀。
        for (int i = 1; i < history.size(); i++) {
            if (history.get(i).getRole() == MsgRole.USER) starts.add(i);
        }
        // 起点越靠后，保留的消息越少。找到满足预算的最早起点。
        int low = 0;
        int high = starts.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            List<Msg> tail = history.subList(starts.get(mid), history.size());
            if (context.countTokens(tail) <= context.targetTokens()) high = mid;
            else low = mid + 1;
        }
        return low == starts.size() ? Collections.<Msg>emptyList() : history.subList(starts.get(low), history.size());
    }
}
