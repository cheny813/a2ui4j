package io.a2ui4j.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.a2ui4j.core.spec.JavaCompatibleRegexFactory;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * catalog → JSON Schema 生成契约验证：generate(catalog) 产出自包含的
 * agent→renderer 消息流 schema（{"type":"array"} 包装），供宿主作为结构化
 * 输出约束使用。核心断言是白名单语义——只有给定 catalog 白名单内的组件与
 * 函数能通过该 schema（catalog 驱动而非捆绑 basic catalog 硬编码）。
 */
class CatalogToJsonSchemaTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static CatalogApi basicCatalog() throws Exception {
        try (var in = CatalogToJsonSchemaTest.class.getResourceAsStream(
                "/spec/v1_0/catalogs/basic/catalog.json")) {
            return JsonCatalog.load(MAPPER.readTree(in));
        }
    }

    private static CatalogApi customCatalog() {
        try {
            return JsonCatalog.load(MAPPER.readTree("""
                {"catalogId":"test:custom","protocolVersion":"1.0",
                 "$defs":{
                   "anyComponent":{"oneOf":[{"$ref":"#/components/Card"},{"$ref":"#/components/Panel"}]},
                   "anyFunction":{"oneOf":[{"$ref":"#/functions/ping"}]}},
                 "components":{
                   "Card":{"type":"object","properties":{
                     "component":{"const":"Card"},
                     "title":{"$ref":"common_types.json#/$defs/DynamicString"}},
                     "required":["component","title"]},
                   "Panel":{"type":"object","properties":{
                     "component":{"const":"Panel"},
                     "children":{"type":"array"}},
                     "required":["component"]}},
                 "functions":{
                   "ping":{"type":"object","description":"Echoes a value.","returnType":"any",
                     "properties":{
                       "@call":{"const":"ping"},
                       "args":{"type":"object","properties":{"value":{}},"required":["value"]}},
                     "required":["@call","args"]}}}
                """));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Error> validate(JsonNode generatedSchema, String operations) {
        try {
            SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                    .regularExpressionFactory(new JavaCompatibleRegexFactory())
                    .build();
            Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
                    b -> b.schemaRegistryConfig(config)).getSchema(generatedSchema);
            return schema.validate(MAPPER.readTree(operations));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String createSurface(CatalogApi catalog) {
        return "{\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"s1\",\"catalogId\":\"%s\"}}"
                .formatted(catalog.id());
    }

    private static String updateComponents(CatalogApi catalog, String component, String propertiesJson) {
        // 组件对象形状（官方 ComponentCommon）：id + catalog 属性直接顶层，无 props 包装层
        String suffix = propertiesJson.isEmpty() ? "" : "," + propertiesJson;
        return """
                {"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
                  {"id":"x","component":"%s"%s}]}}""".formatted(component, suffix);
    }

    private static String callRendererFunction(CatalogApi catalog, String function) {
        return """
                {"version":"1.0","callRendererFunction":{"surfaceId":"s1","functionCallId":"c1",
                 "callFunction":{"@call":"%s","catalogId":"%s","args":{"value":"x"}}}}"""
                .formatted(function, catalog.id());
    }

    @Test
    void generatedSchemaIsArrayOfAgentMessages() throws Exception {
        JsonNode generated = CatalogToJsonSchema.generate(basicCatalog());

        assertThat(generated.path("type").asText()).isEqualTo("array");
        assertThat(generated.path("minItems").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(generated.path("items").path("$ref").asText())
                .isEqualTo("#/$defs/AgentToRendererEnvelope");
        assertThat(generated.path("$defs").path("AgentToRendererEnvelope").isObject()).isTrue();
    }

    @Test
    void validOperationsPassGeneratedSchema() throws Exception {
        CatalogApi catalog = basicCatalog();
        JsonNode generated = CatalogToJsonSchema.generate(catalog);

        assertThat(validate(generated, "[" + createSurface(catalog) + ",\n"
                + updateComponents(catalog, "Text", "\"text\":\"hi\"") + "]"))
                .isEmpty();
    }

    @Test
    void componentOutsideCatalogWhitelistRejected() throws Exception {
        CatalogApi catalog = basicCatalog();
        JsonNode generated = CatalogToJsonSchema.generate(catalog);

        assertThat(validate(generated, "[" + createSurface(catalog) + ",\n"
                + updateComponents(catalog, "GhostWidget", "") + "]")).isNotEmpty();
    }

    @Test
    void functionOutsideCatalogWhitelistRejected() throws Exception {
        CatalogApi catalog = basicCatalog();
        JsonNode generated = CatalogToJsonSchema.generate(catalog);

        assertThat(validate(generated, "[" + callRendererFunction(catalog, "validate") + "]"))
                .isNotEmpty();
        assertThat(validate(generated, "[" + callRendererFunction(catalog, "required") + "]"))
                .isEmpty();
    }

    @Test
    void customCatalogDrivesItsOwnWhitelist() {
        CatalogApi catalog = customCatalog();
        JsonNode generated = CatalogToJsonSchema.generate(catalog);

        assertThat(validate(generated, "[" + createSurface(catalog) + ",\n"
                + updateComponents(catalog, "Card", "\"title\":\"Hello\"") + "]"))
                .isEmpty();
        assertThat(validate(generated, "[" + createSurface(catalog) + ",\n"
                + updateComponents(catalog, "Text", "\"text\":\"hi\"") + "]")).isNotEmpty();
        assertThat(validate(generated, "[" + callRendererFunction(catalog, "ping") + "]"))
                .isEmpty();
        assertThat(validate(generated, "[" + callRendererFunction(catalog, "regex") + "]"))
                .isNotEmpty();
    }
}
