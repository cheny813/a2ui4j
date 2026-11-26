package io.a2ui4j.core.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.CreateSurface;
import io.a2ui4j.core.message.DeleteSurface;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Direct JSON 推理格式解析测试：哨兵切分、栅栏剥离、块编译与整响应解析。
 * 哨兵标签 &lt;a2ui-json&gt;…&lt;/a2ui-json&gt；块内 JSON 支持对象、数组与逐行对象。
 */
class DirectJsonParserTest {

    private static final String CREATE =
            "{\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"s1\"}}";
    private static final String DELETE =
            "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"s1\"}}";

    private final DirectJsonParser parser = new DirectJsonParser();

    @Test
    void plainProseYieldsSingleTextPart() {
        var parts = parser.parseResponse("你好，这是一段纯文本回复。");
        assertThat(parts).hasSize(1);
        assertThat(((TextPart) parts.get(0)).text()).isEqualTo("你好，这是一段纯文本回复。");
    }

    @Test
    void blockBetweenProseCompilesInOrder() {
        String content = "前文说明<a2ui-json>[" + CREATE + "]</a2ui-json>后文总结";
        var parts = parser.parseResponse(content);
        assertThat(parts).hasSize(3);
        assertThat(parts.get(0)).isEqualTo(new TextPart("前文说明"));
        assertThat(parts.get(1)).isEqualTo(new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null))));
        assertThat(parts.get(2)).isEqualTo(new TextPart("后文总结"));
    }

    @Test
    void fencedJsonInsideBlockIsStripped() {
        String content = "<a2ui-json>\n```json\n[" + CREATE + "]\n```\n</a2ui-json>";
        var parts = parser.parseResponse(content);
        assertThat(parts).hasSize(1);
        assertThat(parts.get(0)).isEqualTo(new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null))));
    }

    @Test
    void sentinelInsideOuterFenceCompiles() {
        // 外层围栏属于散文文本段（保真保留），块内容编译不受影响——栅栏剥离的
        // 验收口径是"格式块可提取编译"，不要求改写散文
        String content = "```json\n<a2ui-json>[" + CREATE + "]</a2ui-json>\n```";
        var parts = parser.parseResponse(content);
        assertThat(parts).filteredOn(p -> p instanceof A2uiPart).hasSize(1);
        assertThat(((A2uiPart) parts.get(1)).a2ui())
                .isEqualTo(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null)));
    }

    @Test
    void jsonlObjectsInsideBlockCompileIndividually() {
        String content = "<a2ui-json>" + CREATE + "\n" + DELETE + "</a2ui-json>";
        var parts = parser.parseResponse(content);
        assertThat(parts).hasSize(1);
        assertThat(parts.get(0)).isEqualTo(new A2uiPart(List.of(
                new CreateSurface("1.0", "s1", null, null, null, null, null), new DeleteSurface("1.0", "s1"))));
    }

    @Test
    void multipleBlocksAndProsePreserveOrder() {
        String content = "一<a2ui-json>[" + CREATE + "]</a2ui-json>二<a2ui-json>[" + DELETE + "]</a2ui-json>三";
        var parts = parser.parseResponse(content);
        assertThat(parts).isEqualTo(List.of(
                new TextPart("一"),
                new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null))),
                new TextPart("二"),
                new A2uiPart(List.of(new DeleteSurface("1.0", "s1"))),
                new TextPart("三")));
    }

    @Test
    void missingCloseTagWithCompleteJsonIsTolerated() {
        String content = "<a2ui-json>[" + CREATE + "]";
        var parts = parser.parseResponse(content);
        assertThat(parts).hasSize(1);
        assertThat(parts.get(0)).isEqualTo(new A2uiPart(List.of(new CreateSurface("1.0", "s1", null, null, null, null, null))));
    }

    @Test
    void missingCloseTagWithIncompleteJsonThrows() {
        String content = "<a2ui-json>{\"version\":\"1.0\",\"createSurface\":{";
        assertThatThrownBy(() -> parser.parseResponse(content))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("未完结");
    }

    @Test
    void invalidCompleteJsonThrowsAllOrNothing() {
        String content = "<a2ui-json>{\"version\":\"1.0\",\"bogus\":{}}</a2ui-json>";
        assertThatThrownBy(() -> parser.parseResponse(content))
                .isInstanceOf(A2uiValidationException.class);
    }

    @Test
    void compileRejectsNonFinalFlag() {
        assertThatThrownBy(() -> parser.compile("[" + CREATE + "]", false))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("整体闭合");
    }

    @Test
    void hasFormatContentDetectsSentinelLevels() {
        assertThat(parser.hasFormatContent("x<a2ui-json>[..]", false)).isTrue();
        assertThat(parser.hasFormatContent("x<a2ui-json>[..]", true)).isFalse();
        assertThat(parser.hasFormatContent("x<a2ui-json>[..]</a2ui-json>y", true)).isTrue();
        assertThat(parser.hasFormatContent("纯文本", false)).isFalse();
        assertThat(parser.hasFormatContent(null, false)).isFalse();
    }

    @Test
    void supportsStreamingAndOpensStream() {
        assertThat(parser.supportsStreaming()).isTrue();
        assertThat(parser.openStream()).isNotNull();
    }

    @Test
    void blankContentYieldsNoParts() {
        assertThat(parser.parseResponse("")).isEmpty();
        assertThat(parser.parseResponse("   \n  ")).isEmpty();
    }
}
