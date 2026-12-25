package cn.m4gic7.miniagent.core.agent;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.event.AgentEvent;
import cn.m4gic7.miniagent.core.message.Msg;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 智能体的惰性响应式调用入口；执行在订阅时开始。 */
public interface Agent {
    /** 完成一轮用户对话并返回最终消息。订阅默认占用订阅线程，同一会话应串行执行。 */
    Mono<Msg> call(Msg input, RuntimeContext context);

    /** 返回执行中的事件流，并在成功时以 AGENT_RESULT 和 AGENT_END 结束。 */
    Flux<AgentEvent> streamEvents(Msg input, RuntimeContext context);

    /** 明确阻塞当前线程执行；仅供同步调用方迁移使用。 */
    default Msg callBlocking(Msg input, RuntimeContext context) throws InterruptedException {
        try {
            return call(input, context).block();
        } catch (RuntimeException failure) {
            Throwable cause = Exceptions.unwrap(failure);
            if (cause instanceof InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            }
            throw failure;
        }
    }
}
