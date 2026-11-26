package io.a2ui4j.core.format;

import java.util.ArrayList;
import java.util.List;

/**
 * 哨兵标签块扫描器：把字符流切分为文本段与格式块段。
 *
 * <p>支持跨 chunk 悬挂：块尾若与哨兵标签前缀重合（如 {@code <a2ui-}），该后缀
 * 持有不产出，待后续 chunk 补齐后统一判定，避免把标签劈成两半误判。
 * 文本段按 chunk 及时产出（只保留悬挂后缀），块内容则累积到闭合。
 */
final class BlockScanner {

    static final String OPEN = "<a2ui-json>";
    static final String CLOSE = "</a2ui-json>";

    private final StringBuilder textBuf = new StringBuilder();
    private final StringBuilder blockBuf = new StringBuilder();
    private boolean inBlock = false;

    /** 喂入增量；返回本次完整确定的段（文本段即刻产出，块段在闭合时产出）。 */
    List<RawResponsePart> feed(String chunk) {
        List<RawResponsePart> out = new ArrayList<>();
        if (inBlock) {
            blockBuf.append(chunk);
        } else {
            textBuf.append(chunk);
        }
        while (true) {
            if (!inBlock) {
                int idx = textBuf.indexOf(OPEN);
                if (idx >= 0) {
                    String before = textBuf.substring(0, idx);
                    if (!before.isBlank()) {
                        out.add(new RawResponsePart.Text(before));
                    }
                    blockBuf.setLength(0);
                    blockBuf.append(textBuf.substring(idx + OPEN.length()));
                    textBuf.setLength(0);
                    inBlock = true;
                    continue;
                }
                int held = heldSuffixLength(textBuf, OPEN);
                int emitLen = textBuf.length() - held;
                if (emitLen > 0) {
                    String text = textBuf.substring(0, emitLen);
                    if (!text.isBlank()) {
                        out.add(new RawResponsePart.Text(text));
                    }
                    textBuf.delete(0, emitLen);
                }
                break;
            }
            int idx = blockBuf.indexOf(CLOSE);
            if (idx >= 0) {
                out.add(new RawResponsePart.Block(blockBuf.substring(0, idx)));
                String rest = blockBuf.substring(idx + CLOSE.length());
                blockBuf.setLength(0);
                textBuf.setLength(0);
                textBuf.append(rest);
                inBlock = false;
                continue;
            }
            break;
        }
        return out;
    }

    /** 会话收尾：打开中的块按未闭合块产出，悬挂文本冲刷为文本段。 */
    List<RawResponsePart> finish() {
        List<RawResponsePart> out = new ArrayList<>();
        if (inBlock) {
            out.add(new RawResponsePart.Block(blockBuf.toString()));
            blockBuf.setLength(0);
            inBlock = false;
        } else if (!textBuf.isEmpty()) {
            String text = textBuf.toString();
            if (!text.isBlank()) {
                out.add(new RawResponsePart.Text(text));
            }
            textBuf.setLength(0);
        }
        return out;
    }

    boolean isInBlock() {
        return inBlock;
    }

    /** 当前打开块的累积内容（含悬挂后缀）；仅在 inBlock 时有意义。 */
    String openBlockContent() {
        return blockBuf.toString();
    }

    /** 当前打开块缓冲尾部被悬挂的字符数（可能是闭合标签前缀）。 */
    int heldLength() {
        return heldSuffixLength(blockBuf, CLOSE);
    }

    /** buf 尾部与 needle 前缀重合的最长长度（悬挂判定）。 */
    static int heldSuffixLength(CharSequence buf, String needle) {
        int max = Math.min(needle.length() - 1, buf.length());
        for (int len = max; len > 0; len--) {
            if (needle.startsWith(buf.subSequence(buf.length() - len, buf.length()).toString())) {
                return len;
            }
        }
        return 0;
    }
}
