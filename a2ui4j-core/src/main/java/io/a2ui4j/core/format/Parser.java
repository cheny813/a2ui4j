package io.a2ui4j.core.format;

import io.a2ui4j.core.message.A2uiEnvelope;
import java.util.ArrayList;
import java.util.List;

/**
 * 推理格式解析器基类：把大模型回复中的格式块编译为 wire 消息。
 *
 * <p>子类实现一种推理格式（如 Direct JSON 哨兵格式），负责切分（unwrap）、编译（compile）
 * 与哨兵探测（hasFormatContent）；本类提供整响应解析的模板方法与流式开关。
 * 编译层只负责编译不做协议校验——结构绑定由编解码器承担，出站 schema 校验由
 * 校验器叠加承担，渲染端状态应用属于宿主职责。
 */
public abstract class Parser {

    /** 把原始响应切分为文本段与格式块段（哨兵标签级切分，不编译）。 */
    public abstract List<RawResponsePart> unwrap(String content);

    /**
     * 把一个格式块编译为 wire 消息。块内 JSON 必须整体闭合时才允许 isFinal=true；
     * {@code isFinal=false} 的增量编译仅对显式支持的格式有意义。
     */
    public abstract List<A2uiEnvelope> compile(String formatContent, boolean isFinal);

    /** 哨兵标签级探测，不编译——供流式调用方廉价判断回复里是否含格式块。 */
    public abstract boolean hasFormatContent(String content, boolean requireComplete);

    /**
     * 整响应解析：切分 → 逐块编译（全有或全无，任何块编译失败即整体抛错）。
     * 返回文本段与编译后消息段的有序序列。
     */
    public final List<ResponsePart> parseResponse(String content) {
        List<ResponsePart> out = new ArrayList<>();
        for (RawResponsePart part : unwrap(content)) {
            if (part instanceof RawResponsePart.Text text) {
                if (!text.text().isBlank()) {
                    out.add(new TextPart(text.text()));
                }
            } else if (part instanceof RawResponsePart.Block block) {
                List<A2uiEnvelope> messages = compile(block.content(), true);
                if (!messages.isEmpty()) {
                    out.add(new A2uiPart(messages));
                }
            }
        }
        return out;
    }

    /** 是否支持流式解析；默认不支持。 */
    public boolean supportsStreaming() {
        return false;
    }

    /** 打开流式解析会话；默认不支持。 */
    public ResponseStream openStream() {
        throw new UnsupportedOperationException("此推理格式不支持流式解析");
    }
}
