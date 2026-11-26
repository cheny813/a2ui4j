package io.a2ui4j.core.format;

/** 响应中的纯文本片段。 */
public record TextPart(String text) implements ResponsePart, StreamPart {

    public TextPart {
        if (text == null) {
            throw new IllegalArgumentException("text must not be null");
        }
    }
}
