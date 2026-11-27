package io.a2ui4j.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.parse.OperationParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * catalog 加载即过官方 catalog_definition.json schema；缺失必需键或
 * 组件定义不合规即拒绝并给出字段级错误；knownComponents 供给白名单且不含
 * 协议保留组件 Surface。合法夹具使用捆绑的官方 basic catalog（位于
 * a2ui4j-core 资源目录，catalog 模块测试期经 classpath 可见）。
 */
class JsonCatalogTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode basicCatalog() throws Exception {
        try (var in = JsonCatalogTest.class.getResourceAsStream("/spec/v1_0/catalogs/basic/catalog.json")) {
            assertThat(in).as("basic catalog resource from a2ui4j-core").isNotNull();
            return MAPPER.readTree(in);
        }
    }

    private static JsonNode doc(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 除被测缺失项外全部合规的最小 catalog 骨架。 */
    private static final String MINIMAL = """
            {"catalogId":"test:minimal","protocolVersion":"1.0",
             "$defs":{"anyComponent":{"type":"object"},"anyFunction":{"type":"object"}}}
            """;

    @Test
    void bundledBasicCatalogLoads() throws Exception {
        CatalogApi catalog = JsonCatalog.load(basicCatalog());

        assertThat(catalog.id()).isEqualTo("https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json");
        assertThat(catalog.protocolVersion()).isEqualTo("1.0");
        // 白名单全集：官方 catalog 组件名；Surface 是协议保留组件，不在任何 catalog 内
        assertThat(catalog.knownComponents()).contains("Text", "Row", "Column").doesNotContain("Surface");
        assertThat(catalog.components()).containsKey("Text").doesNotContainKey("NoSuchComponent");
        assertThat(catalog.functions()).containsKey("required");
        assertThat(catalog.instructions()).contains("formatString");
        assertThat(catalog.toJson().get("catalogId").asText()).isEqualTo(catalog.id());
    }

    @Test
    void loadFromPathIsEquivalentToLoadFromNode(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("catalog.json");
        Files.writeString(file, basicCatalog().toString());

        CatalogApi catalog = JsonCatalog.load(file);

        assertThat(catalog.id())
                .isEqualTo("https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json");
    }

    @Test
    void missingCatalogIdRejectedWithFieldLevelError() {
        JsonNode broken = doc(MINIMAL.replace("\"catalogId\":\"test:minimal\",", ""));

        A2uiCatalogException e = catchThrowableOfType(
                () -> JsonCatalog.load(broken), A2uiCatalogException.class);

        assertThat(e.code()).isEqualTo("CATALOG_ERROR");
        assertThat(e.getMessage()).contains("catalogId");
        assertThat(e.issues()).anySatisfy(issue -> assertThat(issue.message()).contains("catalogId"));
    }

    @Test
    void missingAnyFunctionRejected() {
        JsonNode broken = doc(MINIMAL.replace(",\"anyFunction\":{\"type\":\"object\"}", ""));

        A2uiCatalogException e = catchThrowableOfType(
                () -> JsonCatalog.load(broken), A2uiCatalogException.class);

        assertThat(e.code()).isEqualTo("CATALOG_ERROR");
        assertThat(e.getMessage()).contains("anyFunction");
    }

    @Test
    void malformedComponentDefinitionRejectedWithLocation() {
        JsonNode broken = doc("""
                {"catalogId":"test:minimal","protocolVersion":"1.0",
                 "$defs":{"anyComponent":{"type":"object"},"anyFunction":{"type":"object"}},
                 "components":{"Text":42}}
                """);

        A2uiCatalogException e = catchThrowableOfType(
                () -> JsonCatalog.load(broken), A2uiCatalogException.class);

        assertThat(e.code()).isEqualTo("CATALOG_ERROR");
        // networknt 2.x 的实例路径为 JSON Pointer 形式（1.x 是 "$.components.Text"）
        assertThat(e.issues()).anySatisfy(issue ->
                assertThat(issue.instancePath()).contains("/components/Text"));
    }

    @Test
    void protocolVersionFallsBackToOfficialDefault() {
        JsonNode withoutVersion = doc(MINIMAL.replace("\"protocolVersion\":\"1.0\",", ""));

        CatalogApi catalog = JsonCatalog.load(withoutVersion);

        // 官方 schema 声明：protocolVersion 缺省语义为 0.9（description 明示）
        assertThat(catalog.protocolVersion()).isEqualTo("0.9");
    }

    @Test
    void knownComponentsFeedOperationParserWhitelist() throws Exception {
        CatalogApi catalog = JsonCatalog.load(basicCatalog());

        String hallucinated = """
                [{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
                  {"id":"x","component":"GhostWidget","props":{}}]}}]""";
        assertThatThrownBy(() -> OperationParser.parse(hallucinated, "s1", catalog.id(),
                catalog.knownComponents()))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("GhostWidget");

        String legitimate = """
                [{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s"}},
                 {"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
                  {"id":"x","component":"Text","props":{"content":{"value":"hi"}}}]}}]"""
                .formatted(catalog.id());
        List<A2uiEnvelope> out = OperationParser.parse(legitimate, "s1", catalog.id(),
                catalog.knownComponents());
        assertThat(out).hasSize(2);
    }
}
