package io.a2ui4j.core.spec;

/** 一条协议校验失败。instancePath 指向违规数据在实例中的位置（形如 $.createSurface.surfaceId）。 */
public record ValidationIssue(
        String instancePath,
        String message,
        String schemaLocation) {
}
