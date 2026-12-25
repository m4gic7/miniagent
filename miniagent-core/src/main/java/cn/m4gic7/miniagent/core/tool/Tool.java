package cn.m4gic7.miniagent.core.tool;

import java.util.Map;

/** 可由模型请求调用的本地工具。T 是业务返回类型，不需要工具自行拼接模型消息。 */
public interface Tool<T> {
    /** 返回稳定的工具定义，注册时读取，名称在同一个 Toolkit 内必须唯一。 */
    ToolSchema schema();

    /**
     * 执行业务操作。实现方负责校验参数和用户权限，不应信任模型传入的身份信息。
     *
     * @param input 模型生成的实际参数，顶层只读，可能含有显式的 null
     * @param context 由应用传入的本次调用上下文，不会作为工具参数发送给模型
     * @return 可向模型公开的结果；字符串原样返回，其他类型由 Toolkit 转为 JSON
     * @throws Exception 业务执行失败；中断异常由调用方处理
     */
    T execute(Map<String, Object> input, ToolContext context) throws Exception;

    /** 工具主动返回的失败；消息必须可以公开给模型。 */
    final class ExecutionFailure extends Exception {
        public ExecutionFailure(String message) {
            super(message);
        }
    }
}
