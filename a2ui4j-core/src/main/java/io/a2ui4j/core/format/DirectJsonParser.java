package io.a2ui4j.core.format;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.codec.A2uiCodec;
import io.a2ui4j.core.message.A2uiEnvelope;
import java.util.ArrayList;
import java.util.List;

/**
 * Direct JSON 推理格式：大模型在 &lt;a2ui-json&gt;…&lt;/a2ui-json&gt; 哨兵标签内
 * 输出 A2UI wire 载荷（JSON 对象、数组或逐行对象），标签之外为普通散文。
 *
 * <p>块内 JSON 必须整体闭合后才编译（{@code compile(…, false)} 一律拒绝）；
 * 流式模式下由 {@link DirectJsonResponseStream} 按增量字符串修复策略边收边编译，
 * 未闭合的值等待而非报错。markdown 围栏包裹无需显式剥离——围栏反引号在
 * JSON 结构之外，增量读取器按杂讯跳过。
 */
public final class DirectJsonParser extends Parser {

    private static final A2uiCodec CODEC = new A2uiCodec();

    @Override
    public List<RawResponsePart> unwrap(String content) {
        BlockScanner scanner = new BlockScanner();
        List<RawResponsePart> parts = new ArrayList<>(scanner.feed(content == null ? "" : content));
        parts.addAll(scanner.finish());
        return parts;
    }

    @Override
    public List<A2uiEnvelope> compile(String formatContent, boolean isFinal) {
        if (!isFinal) {
            throw new A2uiValidationException(
                    "Direct JSON 块内 JSON 必须整体闭合后才可编译，不支持 isFinal=false 的增量编译");
        }
        PartialJsonReader reader = new PartialJsonReader();
        reader.append(formatContent == null ? "" : formatContent);
        return bind(reader.drainFinal());
    }

    @Override
    public boolean hasFormatContent(String content, boolean requireComplete) {
        if (content == null) {
            return false;
        }
        int open = content.indexOf(BlockScanner.OPEN);
        if (open < 0) {
            return false;
        }
        return !requireComplete || content.indexOf(BlockScanner.CLOSE, open) >= 0;
    }

    @Override
    public boolean supportsStreaming() {
        return true;
    }

    @Override
    public ResponseStream openStream() {
        return new DirectJsonResponseStream();
    }

    /** 把提取出的 JSON 值文本绑定为类型化消息：对象单绑，数组逐元素绑定。 */
    static List<A2uiEnvelope> bind(List<String> values) {
        List<A2uiEnvelope> out = new ArrayList<>();
        for (String value : values) {
            String trimmed = value.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("[")) {
                out.addAll(CODEC.decodeAll(trimmed));
            } else {
                out.add(CODEC.decode(trimmed));
            }
        }
        return out;
    }
}
