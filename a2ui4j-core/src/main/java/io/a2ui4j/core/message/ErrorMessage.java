package io.a2ui4j.core.message;

/**
 * wire 键 "error"，对应 schema 的两种形态：
 * 校验失败形态（code 取值限定于 VALIDATION_FAILED / UNALLOWED_PARENT / UNALLOWED_CHILD，
 * 须带 path + message + surfaceId）与通用形态（code + message + surfaceId 与
 * functionCallId 二者取一）。通用形态允许携带额外属性，编解码器只绑定此处列出的公共字段。
 */
public record ErrorMessage(
        String version,
        String code,
        String surfaceId,
        String functionCallId,
        String path,
        String message) implements RendererToAgentMessage {
}
