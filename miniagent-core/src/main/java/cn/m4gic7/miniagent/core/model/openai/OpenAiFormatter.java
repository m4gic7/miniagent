package cn.m4gic7.miniagent.core.model.openai;

import cn.m4gic7.miniagent.core.message.ContentBlock;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.message.MsgRole;
import cn.m4gic7.miniagent.core.message.TextBlock;
import cn.m4gic7.miniagent.core.message.ToolResultBlock;
import cn.m4gic7.miniagent.core.message.ToolUseBlock;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import cn.m4gic7.miniagent.core.model.TokenUsage;
import cn.m4gic7.miniagent.core.model.openai.OpenAiProtocol.*;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 在 MiniAgent 消息和 Chat Completions 协议之间转换，不负责工具执行。 */
final class OpenAiFormatter {
    /** 协议字段使用下划线命名；厂商扩展字段可以忽略。 */
    private static final ObjectMapper JSON = new ObjectMapper()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .setDefaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL,
                    JsonInclude.Include.ALWAYS))
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** 函数实参必须是一个完整 JSON 对象，保留其原始字段名。 */
    private static final TypeReference<Map<String, Object>> INPUT = new TypeReference<>() {};

    private OpenAiFormatter() {}

    static byte[] encode(ChatRequest request, String model, String host) {
        Request body = new Request();
        body.model = model;
        body.temperature = request.getOptions().getTemperature();
        body.maxTokens = request.getOptions().getMaxTokens();
        body.topP = request.getOptions().getTopP();
        if ("api.deepseek.com".equalsIgnoreCase(host)) body.thinking = new Thinking();
        if (!request.getTools().isEmpty()) {
            body.tools = request.getTools().stream().map(FunctionTool::new).toList();
        }
        try {
            for (Msg msg : request.getMessages()) {
                if (msg.getRole() == MsgRole.TOOL) {
                    // 协议要求每个调用编号对应一条独立的 tool 消息。
                    for (ToolResultBlock result : msg.getContentBlocks(ToolResultBlock.class)) {
                        Message message = new Message();
                        message.role = "tool";
                        message.toolCallId = result.getCallId();
                        message.content = result.isError() ? "工具执行失败：" + result.getOutput() : result.getOutput();
                        body.messages.add(message);
                    }
                    continue;
                }
                Message message = new Message();
                message.role = msg.getRole().name().toLowerCase(Locale.ROOT);
                message.content = msg.getTextContent();
                for (ToolUseBlock block : msg.getContentBlocks(ToolUseBlock.class)) {
                    if (message.toolCalls == null) message.toolCalls = new ArrayList<>();
                    Call call = new Call();
                    call.id = block.getCallId();
                    call.type = "function";
                    call.function = new Function();
                    call.function.name = block.getName();
                    call.function.arguments = JSON.writeValueAsString(block.getInput());
                    message.toolCalls.add(call);
                }
                body.messages.add(message);
            }
            return JSON.writeValueAsBytes(body);
        } catch (IOException e) {
            throw new IllegalArgumentException("模型请求无法编码为 JSON");
        }
    }

    static ChatResponse decode(byte[] body) {
        try {
            Response response = JSON.readValue(body, Response.class);
            if (response == null || response.choices == null || response.choices.isEmpty()
                    || response.choices.getFirst() == null) {
                throw new IllegalStateException("模型响应缺少候选回复");
            }
            Choice choice = response.choices.getFirst();
            Message message = choice.message;
            if (message == null || !"assistant".equals(message.role)) {
                throw new IllegalStateException("模型响应缺少助手消息");
            }
            // 不解析或执行被截断、过滤的函数参数。保留截断的文本供 Agent 判断结束原因。
            boolean truncated = "length".equals(choice.finishReason);
            if ("content_filter".equals(choice.finishReason) || "function_call".equals(choice.finishReason)) {
                throw new IllegalStateException("模型未返回可用结果：" + choice.finishReason);
            }
            List<ContentBlock> blocks = new ArrayList<>();
            if (message.content != null && !message.content.isEmpty()) blocks.add(new TextBlock(message.content));
            if ("tool_calls".equals(choice.finishReason) && (message.toolCalls == null || message.toolCalls.isEmpty())) {
                throw new IllegalStateException("模型未提供工具调用列表");
            }
            if (!truncated && message.toolCalls != null) {
                for (Call call : message.toolCalls) {
                    if (call == null || !"function".equals(call.type) || call.function == null
                            || call.function.arguments == null) {
                        throw new IllegalStateException("工具调用格式不完整");
                    }
                    Map<String, Object> input = JSON.readValue(call.function.arguments, INPUT);
                    if (input == null) throw new IllegalStateException("工具参数必须是 JSON 对象");
                    blocks.add(new ToolUseBlock(call.id, call.function.name, input));
                }
            }
            if (blocks.isEmpty()) {
                throw new IllegalStateException(truncated ? "模型输出被截断" : "助手消息为空");
            }
            Usage u = response.usage;
            TokenUsage usage = u == null || u.promptTokens == null || u.completionTokens == null || u.totalTokens == null
                    ? null : new TokenUsage(u.promptTokens, u.completionTokens, u.totalTokens);
            return new ChatResponse(Msg.assistant(blocks.toArray(ContentBlock[]::new)), usage, choice.finishReason);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("模型响应或工具参数格式无效", e);
        }
    }
}
