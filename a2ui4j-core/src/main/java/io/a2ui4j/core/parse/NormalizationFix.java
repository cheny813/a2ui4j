package io.a2ui4j.core.parse;

/**
 * 一次 normalize 修复动作的记录。
 *
 * @param type         修复类型
 * @param messageIndex 修复涉及的消息在输入序列中的下标；插入的前导记为 0（它必然位于输出序列首位）
 * @param detail       人可读的修复说明，例如 {@code "surfaceId \"x\" -> \"s1\""}
 */
public record NormalizationFix(Type type, int messageIndex, String detail) {

    /** normalize 修复器的已知修复类型，对应大模型输出的已知缺陷模式。 */
    public enum Type {
        /** 缺失 createSurface 前导，已按目标身份补入。 */
        INSERTED_CREATE_SURFACE,
        /** 漂移的 surfaceId 已重写为目标值。 */
        REWROTE_SURFACE_ID,
        /** createSurface 的 catalogId 已归位为目标 catalog。 */
        REWROTE_CATALOG_ID,
        /** 漏失或错写的 version 字段已修复为 "1.0"。 */
        REPAIRED_VERSION
    }
}
