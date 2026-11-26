package io.a2ui4j.core.format;

/**
 * 流式产出的片段：文本片段或编译完成的 A2UI 消息集。
 * {@link Parser#parseResponse(String)} 与 {@link ResponseStream} 共用同一组片段类型。
 */
public sealed interface StreamPart permits TextPart, A2uiPart {
}
