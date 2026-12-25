package cn.m4gic7.miniagent.core.model.openai;

import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.model.ChatRequest;
import cn.m4gic7.miniagent.core.model.ChatResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CancellationException;

/** OpenAI 兼容的非流式 Chat Completions 客户端，可在多个会话之间复用。 */
public final class OpenAiChatModel implements ChatModel {
    /** 完整请求地址，保留服务商或网关指定的路径前缀。 */
    private final URI endpoint;
    /** 仅用于请求头的认证密钥，禁止写入日志或异常。 */
    private final String apiKey;
    /** 服务商提供的模型标识。 */
    private final String model;
    /** 仅用于本地上下文预算，不作为请求参数发送。 */
    private final int contextWindowSize;
    /** 单次 HTTP 请求的超时时间，不是整个 Agent 任务的时限。 */
    private final Duration timeout;
    /** 复用连接，不跟随重定向，防止认证信息被转发。 */
    private final HttpClient client;

    private OpenAiChatModel(Builder builder) {
        endpoint = endpointFor(builder.baseUrl);
        if (builder.apiKey == null || builder.apiKey.isBlank()
                || builder.apiKey.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new IllegalArgumentException("请提供有效的 API Key");
        }
        if (builder.model == null || builder.model.isBlank()) {
            throw new IllegalArgumentException("模型名称不能为空");
        }
        if (builder.timeout == null || !builder.timeout.isPositive()) {
            throw new IllegalArgumentException("请求超时时间必须为正数");
        }
        apiKey = builder.apiKey;
        model = builder.model;
        contextWindowSize = builder.contextWindowSize;
        timeout = builder.timeout;
        client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    private static URI endpointFor(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException("服务地址不能为空");
        URI base = URI.create(baseUrl);
        if (base.getHost() == null || base.getUserInfo() != null || base.getRawQuery() != null
                || base.getRawFragment() != null || !("https".equalsIgnoreCase(base.getScheme())
                || "http".equalsIgnoreCase(base.getScheme()))) {
            throw new IllegalArgumentException("请提供不含身份信息、查询参数或片段的 HTTP(S) 服务地址");
        }
        String url = baseUrl.replaceFirst("/+$", "");
        return URI.create(url.endsWith("/chat/completions") ? url : url + "/chat/completions");
    }

    @Override
    public int getContextWindowSize() {
        return contextWindowSize;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        byte[] body = OpenAiFormatter.encode(request, model, endpoint.getHost());
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<byte[]> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofByteArray());
            // 不把可能含有请求数据或凭证的服务端错误正文暴露给调用方。
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("模型请求失败，HTTP " + response.statusCode());
            }
            return OpenAiFormatter.decode(response.body());
        } catch (HttpTimeoutException e) {
            throw new IllegalStateException("模型请求超时", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("模型请求被中断");
        } catch (IOException e) {
            throw new IllegalStateException("模型请求传输失败", e);
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 配置服务地址、密钥、模型和超时；不自动读取环境变量。 */
    public static final class Builder {
        /** 必填，避免切换模型时误将密钥发送给其他厂商。DeepSeek 使用 https://api.deepseek.com。 */
        private String baseUrl;
        /** 必填，建议由调用方从环境变量读取。 */
        private String apiKey;
        /** 必填，例如 deepseek-flash。 */
        private String model;
        /** 模型上下文窗口大小，单位为 Token，0 表示未声明。 */
        private int contextWindowSize;
        /** 默认每次推理最多等待两分钟。 */
        private Duration timeout = Duration.ofMinutes(2);

        private Builder() {}

        public Builder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        public Builder apiKey(String apiKey) {
            this.apiKey = apiKey;
            return this;
        }

        public Builder model(String model) {
            this.model = model;
            return this;
        }

        /** 配置服务商实际提供的窗口大小，不按模型名称猜测。 */
        public Builder contextWindowSize(int tokens) {
            if (tokens <= 0) throw new IllegalArgumentException("模型窗口必须为正数");
            this.contextWindowSize = tokens;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public OpenAiChatModel build() {
            return new OpenAiChatModel(this);
        }
    }
}
