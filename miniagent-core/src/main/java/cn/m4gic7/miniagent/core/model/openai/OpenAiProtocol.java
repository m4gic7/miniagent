package cn.m4gic7.miniagent.core.model.openai;

import cn.m4gic7.miniagent.core.tool.ToolSchema;
import java.util.ArrayList;
import java.util.List;

/** 仅供适配器使用的协议对象。字段由 Jackson 按 snake_case 映射，不改变 Core 的消息格式。 */
final class OpenAiProtocol {
    private OpenAiProtocol() {}

    static final class Request {
        /** 服务端模型标识。 */
        public String model;
        /** 顺序发送的对话历史。 */
        public final List<Message> messages = new ArrayList<>();
        /** 可用函数定义；没有工具时省略。 */
        public List<FunctionTool> tools;
        /** 输出采样温度。 */
        public Double temperature;
        /** 单次输出的 Token 上限。 */
        public Integer maxTokens;
        /** 核采样累计概率。 */
        public Double topP;
        /** 非流式请求，等待完整 JSON 回复。 */
        public final boolean stream = false;
        /** 仅 DeepSeek 官方端点使用的思考模式配置。 */
        public Thinking thinking;
    }

    static final class Thinking {
        /** 现有消息历史不保存推理字段，因此显式使用非思考模式。 */
        public final String type = "disabled";
    }

    static final class FunctionTool {
        /** 当前仅支持本地函数调用。 */
        public final String type = "function";
        /** 函数名、描述及参数结构，不包含业务实现。 */
        public final ToolSchema function;

        FunctionTool(ToolSchema function) {
            this.function = function;
        }
    }

    static final class Message {
        /** system、user、assistant 或 tool。 */
        public String role;
        /** 对话正文或工具输出；仅发起工具调用时可以为空。 */
        public String content;
        /** 助手在同一次推理中发出的函数调用。 */
        public List<Call> toolCalls;
        /** 仅工具结果使用，指向助手消息中的调用编号。 */
        public String toolCallId;
    }

    static final class Call {
        /** 模型分配的调用编号，回传时保持不变。 */
        public String id;
        /** 调用类型，当前只支持 function。 */
        public String type;
        /** 目标函数和实参。 */
        public Function function;
    }

    static final class Function {
        /** 已注册的工具名称。 */
        public String name;
        /** 对象编码成的 JSON 字符串，不是嵌套 JSON 对象。 */
        public String arguments;
    }

    static final class Response {
        /** 候选回复，当前只取第一个。 */
        public List<Choice> choices;
        /** 服务未报告用量时为空。 */
        public Usage usage;
    }

    static final class Choice {
        /** 本次推理生成的助手消息。 */
        public Message message;
        /** 停止原因，如 stop、length 或 tool_calls。 */
        public String finishReason;
    }

    static final class Usage {
        /** 输入消耗的 Token 数。 */
        public Integer promptTokens;
        /** 模型生成的 Token 数。 */
        public Integer completionTokens;
        /** 服务报告的总 Token 数。 */
        public Integer totalTokens;
    }
}
