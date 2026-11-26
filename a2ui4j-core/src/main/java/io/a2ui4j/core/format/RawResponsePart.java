package io.a2ui4j.core.format;

/**
 * 整段响应的原始切分结果：哨兵标签把大模型回复切成文本段与格式块段。
 * 本层只切分不编译，编译发生在 {@link Parser#parseResponse(String)}。
 */
public sealed interface RawResponsePart permits RawResponsePart.Text, RawResponsePart.Block {

    /** 哨兵标签之外的纯文本段。 */
    record Text(String text) implements RawResponsePart {
    }

    /** 哨兵标签之内的格式块原文（未编译）。 */
    record Block(String content) implements RawResponsePart {
    }
}
