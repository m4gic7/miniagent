package cn.m4gic7.miniagent.core.message;

import java.util.Objects;

public final class TextBlock implements ContentBlock {
    /** 该内容块承载的消息正文。 */
    private final String text;

    public TextBlock(String text) {
        Objects.requireNonNull(text, "text");
        this.text = text;
    }

    public String getText() {
        return text;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof TextBlock)) {
            return false;
        }
        TextBlock other = (TextBlock) obj;
        return text.equals(other.text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(text);
    }
}
