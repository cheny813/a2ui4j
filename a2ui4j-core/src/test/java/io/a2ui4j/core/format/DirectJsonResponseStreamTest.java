package io.a2ui4j.core.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.CreateSurface;
import io.a2ui4j.core.message.DeleteSurface;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Direct JSON 流式解析测试：跨 chunk 哨兵悬挂、增量编译（收到多少编译多少、
 * 未闭合字段等待而非报错）、块闭合终态收尾。文本段与完整闭合值均及时产出。
 */
class DirectJsonResponseStreamTest {

    private static final String CREATE =
            "{\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"s1\"}}";
    private static final String DELETE =
            "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"s1\"}}";

    private final DirectJsonParser parser = new DirectJsonParser();

    @Test
    void textIsFlushedPromptly() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("你好")).isEqualTo(List.of(new TextPart("你好")));
        assertThat(stream.close()).isEmpty();
    }

    @Test
    void sentinelSplitAcrossChunksIsDetected() {
        ResponseStream stream = parser.openStream();
        // "A" 不可能与哨兵前缀重合，及时产出；"<a2ui-" 悬挂等待
        assertThat(stream.feed("A<a2ui-")).isEqualTo(List.of(new TextPart("A")));
        assertThat(stream.feed("json>" + CREATE)).isEqualTo(List.of(
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)))));
        assertThat(stream.isInBlock()).isTrue();
    }

    @Test
    void objectCompletingMidStreamEmitsImmediately() {
        ResponseStream stream = parser.openStream();
        // 顶层数组的直接元素闭合即产出，数组本身未闭合不阻塞
        assertThat(stream.feed("<a2ui-json>[" + CREATE)).isEqualTo(List.of(
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)))));
        assertThat(stream.feed("," + DELETE + "]")).isEqualTo(List.of(
                new A2uiPart(List.of(new DeleteSurface("1.0", "s1")))));
        assertThat(stream.isInBlock()).isTrue();
    }

    @Test
    void incompleteObjectWaitsWithoutError() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("<a2ui-json>{\"version\":\"1.0\",\"createSurface\":{\"sur")).isEmpty();
        assertThat(stream.isInBlock()).isTrue();
        assertThat(stream.feed("faceId\":\"s1\"}}")).isEqualTo(List.of(
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)))));
        // 对象已产出，会话收尾无新增
        assertThat(stream.close()).isEmpty();
    }

    @Test
    void closeWithCompleteJsonInsideUnclosedBlockIsTolerated() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("<a2ui-json>[" + CREATE + "]")).isEqualTo(List.of(
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)))));
        assertThat(stream.close()).isEmpty();
    }

    @Test
    void closeWithIncompleteJsonThrows() {
        ResponseStream stream = parser.openStream();
        stream.feed("<a2ui-json>{\"version\":\"1.0\",\"createSurface\":{");
        assertThatThrownBy(stream::close)
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("未完结");
    }

    @Test
    void fencedJsonStreamingCompiles() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("<a2ui-json>\n```json\n[" + CREATE)).isEqualTo(List.of(
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)))));
        // 围栏反引号在 JSON 结构之外，按杂讯跳过；数组闭合不重复产出
        assertThat(stream.feed("]\n```</a2ui-json>")).isEmpty();
        assertThat(stream.isInBlock()).isFalse();
        assertThat(stream.close()).isEmpty();
    }

    @Test
    void twoBlocksAndProseStreamInOrder() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("一<a2ui-json>[" + CREATE + "]</a2ui-json>二")).isEqualTo(List.of(
                new TextPart("一"),
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null))),
                new TextPart("二")));
        assertThat(stream.feed("<a2ui-json>[" + DELETE + "]</a2ui-json>三")).isEqualTo(List.of(
                new A2uiPart(List.of(new DeleteSurface("1.0", "s1"))),
                new TextPart("三")));
        assertThat(stream.close()).isEmpty();
    }

    @Test
    void blankTextChunksProduceNoParts() {
        ResponseStream stream = parser.openStream();
        assertThat(stream.feed("\n\n")).isEmpty();
        assertThat(stream.close()).isEmpty();
    }
}
