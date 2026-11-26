package io.a2ui4j.core.format;

import io.a2ui4j.core.message.A2uiEnvelope;
import java.util.ArrayList;
import java.util.List;

/**
 * Direct JSON 流式解析会话：哨兵标签跨 chunk 悬挂判定 + 块内增量编译。
 *
 * <p>语义：收到多少编译多少——块内完整闭合的顶层值（或顶层数组的直接元素）随到随产出；
 * 未闭合的值等待而非报错；块闭合（收到闭合标签或会话收尾）时按终态语义收尾，
 * 仍有未完结 JSON 则抛错。编译失败的异常向上抛出，此前已产出的片段保留在宿主侧。
 */
final class DirectJsonResponseStream implements ResponseStream {

    private final BlockScanner scanner = new BlockScanner();
    /** 当前打开块的增量读取器；块闭合后重建。 */
    private PartialJsonReader reader;
    /** 已喂入 reader 的当前块内容长度。 */
    private int readerFed = 0;

    @Override
    public List<StreamPart> feed(String chunk) {
        List<StreamPart> out = new ArrayList<>();
        for (RawResponsePart part : scanner.feed(chunk)) {
            if (part instanceof RawResponsePart.Text text) {
                out.add(new TextPart(text.text()));
            } else if (part instanceof RawResponsePart.Block block) {
                out.addAll(finalizeBlock(block.content()));
            }
        }
        if (scanner.isInBlock()) {
            out.addAll(compileIncremental());
        }
        return out;
    }

    @Override
    public List<StreamPart> close() {
        List<StreamPart> out = new ArrayList<>();
        if (scanner.isInBlock()) {
            out.addAll(finalizeBlock(scanner.openBlockContent()));
            scanner.finish();
        } else {
            out.addAll(toStreamParts(scanner.finish()));
        }
        return out;
    }

    @Override
    public boolean isInBlock() {
        return scanner.isInBlock();
    }

    /** 块闭合：喂入剩余内容并按终态语义编译（未完结 JSON 抛错）。 */
    private List<StreamPart> finalizeBlock(String content) {
        ensureReader();
        if (content.length() > readerFed) {
            reader.append(content.substring(readerFed));
            readerFed = content.length();
        }
        List<A2uiEnvelope> messages = DirectJsonParser.bind(reader.drainFinal());
        reader = null;
        readerFed = 0;
        if (messages.isEmpty()) {
            return List.of();
        }
        return List.of(new A2uiPart(messages));
    }

    /** 打开块内的增量编译：只产出新近闭合的值，未闭合的等待。 */
    private List<StreamPart> compileIncremental() {
        ensureReader();
        String open = scanner.openBlockContent();
        int limit = open.length() - scanner.heldLength();
        if (limit > readerFed) {
            reader.append(open.substring(readerFed, limit));
            readerFed = limit;
        }
        List<A2uiEnvelope> messages = DirectJsonParser.bind(reader.drainComplete());
        if (messages.isEmpty()) {
            return List.of();
        }
        return List.of(new A2uiPart(messages));
    }

    private void ensureReader() {
        if (reader == null) {
            reader = new PartialJsonReader();
            readerFed = 0;
        }
    }

    private List<StreamPart> toStreamParts(List<RawResponsePart> parts) {
        List<StreamPart> out = new ArrayList<>();
        for (RawResponsePart part : parts) {
            if (part instanceof RawResponsePart.Text text) {
                out.add(new TextPart(text.text()));
            } else if (part instanceof RawResponsePart.Block block) {
                List<StreamPart> compiled = finalizeBlock(block.content());
                if (!compiled.isEmpty()) {
                    out.addAll(compiled);
                }
            }
        }
        return out;
    }
}
