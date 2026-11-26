package io.a2ui4j.core.format;

import io.a2ui4j.core.message.A2uiEnvelope;
import java.util.List;

/** 响应中编译完成的 A2UI wire 消息片段。 */
public record A2uiPart(List<A2uiEnvelope> a2ui) implements ResponsePart, StreamPart {

    public A2uiPart {
        if (a2ui == null) {
            throw new IllegalArgumentException("a2ui must not be null");
        }
        a2ui = List.copyOf(a2ui);
    }
}
