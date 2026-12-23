package cn.m4gic7.core.model;

import java.util.Objects;

/** 单次请求的生成参数。null 表示不覆盖模型默认值，适配器应省略对应字段。 */
public final class GenerateOptions {
    /** 不指定任何生成参数，适配器应省略所有未设置的字段。 */
    public static final GenerateOptions DEFAULT = new GenerateOptions(null, null, null);

    /** 采样温度，必须是非负有限数。值越低，模型越倾向选择高概率的词元；null 使用模型默认值。 */
    private final Double temperature;

    /** 本次生成的输出 Token 上限，必须为正整数。不是整个会话的上下文窗口大小；null 使用模型默认值。 */
    private final Integer maxTokens;

    /** 核采样的累计概率阈值，范围 [0, 1]。例如 0.9 表示从按概率降序累计达到 90% 的候选词元中采样；null 使用模型默认值。 */
    private final Double topP;

    public GenerateOptions(Double temperature, Integer maxTokens, Double topP) {
        if (temperature != null && (!Double.isFinite(temperature) || temperature < 0)) {
            throw new IllegalArgumentException("temperature must be finite and non-negative");
        }
        if (maxTokens != null && maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens must be positive");
        }
        if (topP != null && (!Double.isFinite(topP) || topP < 0 || topP > 1)) {
            throw new IllegalArgumentException("topP must be between 0 and 1");
        }
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.topP = topP;
    }

    public Double getTemperature() {
        return temperature;
    }

    public Integer getMaxTokens() {
        return maxTokens;
    }

    public Double getTopP() {
        return topP;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof GenerateOptions other)) {
            return false;
        }
        return Objects.equals(temperature, other.temperature)
                && Objects.equals(maxTokens, other.maxTokens)
                && Objects.equals(topP, other.topP);
    }

    @Override
    public int hashCode() {
        return Objects.hash(temperature, maxTokens, topP);
    }
}
