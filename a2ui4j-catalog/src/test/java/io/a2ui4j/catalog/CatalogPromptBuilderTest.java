package io.a2ui4j.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * catalog 驱动的 prompt 生成契约验证。systemPrompt 为纯函数（零 LLM 调用）：
 * 组件签名合成（属性 required/类型来自 catalog schema）、哨兵标签使用说明、
 * 可用函数清单；clientComponents 裁剪组件签名可见集。
 */
class CatalogPromptBuilderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static CatalogApi basicCatalog() throws Exception {
        try (var in = CatalogPromptBuilderTest.class.getResourceAsStream(
                "/spec/v1_0/catalogs/basic/catalog.json")) {
            return JsonCatalog.load(MAPPER.readTree(in));
        }
    }

    private static CatalogApi minimalCatalog() {
        try {
            return JsonCatalog.load(MAPPER.readTree("""
                    {"catalogId":"test:minimal","protocolVersion":"1.0",
                     "$defs":{"anyComponent":{"type":"object"},"anyFunction":{"type":"object"}}}
                    """));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void promptContainsSentinelTagInstructions() throws Exception {
        String prompt = CatalogPromptBuilder.systemPrompt(basicCatalog(), null);

        assertThat(prompt).contains("<a2ui-json>").contains("</a2ui-json>");
        assertThat(prompt).contains("createSurface");
    }

    @Test
    void componentSignatureSynthesizedFromSchema() throws Exception {
        String prompt = CatalogPromptBuilder.systemPrompt(basicCatalog(), null);

        // required 属性带 *；类型标签：$ref 取尾段，type+enum 展示取值域
        assertThat(prompt).contains(
                "- Text(text*: DynamicString, variant: string(caption|body), weight: Weight)");
        assertThat(prompt).contains(
                "- Image(url*: DynamicString, description: DynamicString, "
                        + "fit: string(contain|cover|fill|none|scaleDown), "
                        + "variant: string(icon|avatar|smallFeature|mediumFeature|largeFeature|header), "
                        + "weight: Weight)");
        // 协议管线属性 component（const 判别器）不进签名
        assertThat(prompt).doesNotContain("component*");
    }

    @Test
    void functionListSynthesized() throws Exception {
        String prompt = CatalogPromptBuilder.systemPrompt(basicCatalog(), null);

        assertThat(prompt).contains("- required(value*: any) -> validationResult");
    }

    @Test
    void clientComponentsFiltersComponentSignatures() throws Exception {
        String prompt = CatalogPromptBuilder.systemPrompt(basicCatalog(), Set.of("Text", "Row"));

        assertThat(prompt).contains("Text(");
        assertThat(prompt).doesNotContain("- Image(");
        // 函数清单不受客户端组件能力影响
        assertThat(prompt).contains("- required(");
    }

    @Test
    void nullClientComponentsMeansAllComponents() throws Exception {
        String prompt = CatalogPromptBuilder.systemPrompt(basicCatalog(), null);

        assertThat(prompt).contains("- Text(").contains("- Image(");
    }

    @Test
    void catalogInstructionsAppendedWhenPresent() throws Exception {
        CatalogApi catalog = basicCatalog();
        assertThat(catalog.instructions()).isNotNull();

        String prompt = CatalogPromptBuilder.systemPrompt(catalog, null);

        assertThat(prompt).contains(catalog.instructions());
    }

    @Test
    void minimalCatalogYieldsValidPromptWithoutOptionalSections() {
        String prompt = CatalogPromptBuilder.systemPrompt(minimalCatalog(), Set.of());

        assertThat(prompt).contains("test:minimal");
        assertThat(prompt).contains("<a2ui-json>");
        assertThat(prompt).doesNotContain("## Components").doesNotContain("## Functions");
    }
}
