package io.a2ui4j.core.format;

/**
 * 整响应解析的产物片段：文本段或编译完成的 A2UI 消息段。
 * 与流式片段（{@link StreamPart}）共用 {@link TextPart} / {@link A2uiPart}。
 */
public sealed interface ResponsePart permits TextPart, A2uiPart {
}
