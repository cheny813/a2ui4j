package io.a2ui4j.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.codec.A2uiCodec;
import io.a2ui4j.core.dispatch.InboundDispatcher;
import io.a2ui4j.core.dispatch.RendererToAgentHandler;
import io.a2ui4j.core.format.A2uiPart;
import io.a2ui4j.core.format.DirectJsonParser;
import io.a2ui4j.core.format.ResponsePart;
import io.a2ui4j.core.format.TextPart;
import io.a2ui4j.core.message.Action;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.message.CreateSurface;
import io.a2ui4j.core.message.ErrorMessage;
import io.a2ui4j.core.message.RendererFunctionResponseMessage;
import io.a2ui4j.core.message.CallAgentFunction;
import io.a2ui4j.core.parse.NormalizationFix;
import io.a2ui4j.core.parse.OperationParser;
import io.a2ui4j.core.spec.JavaCompatibleRegexFactory;
import io.a2ui4j.core.spec.SpecSchemaValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 端到端黄金链路：使用捆绑的官方 basic catalog，走通「catalog 加载 → prompt 生成
 * → 大模型响应解析 → normalize 修复 → 逐信封 schema 校验 → 结构化输出 schema
 * → 编解码 round-trip → 渲染端回流消息分发」全流程，验证各模块经公开 API 接线后
 * 的真实协作，而非仅各自单元测试通过。
 */
class GoldenPathEndToEndTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final A2uiCodec CODEC = new A2uiCodec();

    private static CatalogApi basicCatalog() throws Exception {
        try (var in = GoldenPathEndToEndTest.class.getResourceAsStream(
                "/spec/v1_0/catalogs/basic/catalog.json")) {
            assertThat(in).as("basic catalog resource from a2ui4j-core").isNotNull();
            return JsonCatalog.load(MAPPER.readTree(in));
        }
    }

    @Test
    void fullRoundTripFromCatalogToInboundAction() throws Exception {
        CatalogApi catalog = basicCatalog();

        // 1. prompt 生成：哨兵输出契约 + 组件签名来自 catalog
        String prompt = CatalogPromptBuilder.systemPrompt(catalog, Set.of("Text"));
        assertThat(prompt).contains("<a2ui-json>").contains(catalog.id()).contains("Text(");

        // 2. 模拟大模型响应：散文 + 哨兵块内的 wire 消息数组
        String llmOutput = """
                这是为您生成的界面：
                <a2ui-json>
                [
                  {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"%s"}},
                  {"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
                    {"id":"root","component":"Text","text":"你好"}]}}
                ]
                </a2ui-json>
                """.formatted(catalog.id());
        List<ResponsePart> parts = new DirectJsonParser().parseResponse(llmOutput);
        assertThat(parts).hasSize(2);
        assertThat(parts.get(0)).isInstanceOf(TextPart.class);
        assertThat(((TextPart) parts.get(0)).text()).contains("为您生成的界面");
        assertThat(parts.get(1)).isInstanceOf(A2uiPart.class);
        List<A2uiEnvelope> messages = ((A2uiPart) parts.get(1)).a2ui();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(CreateSurface.class);

        // 3. 逐信封 schema 校验（官方捆绑 schema，basic catalog 白名单）
        SpecSchemaValidator validator = SpecSchemaValidator.bundled();
        List<String> wire = new ArrayList<>();
        for (A2uiEnvelope message : messages) {
            String json = CODEC.encode(message);
            wire.add(json);
            assertThat(validator.validateEnvelope(json)).isEmpty();
        }

        // 4. catalog 驱动的结构化输出 schema 亦接受同一批消息
        JsonNode generatedSchema = CatalogToJsonSchema.generate(catalog);
        assertThat(validate(generatedSchema, "[" + String.join(",", wire) + "]")).isEmpty();

        // 5. 编解码 round-trip 无损
        for (String json : wire) {
            assertThat(CODEC.encode(CODEC.decode(json))).isEqualTo(json);
        }

        // 6. 渲染端回流的 action 经分发器路由到宿主 handler
        RecordingHandler handler = new RecordingHandler();
        new InboundDispatcher().dispatch("""
                {"version":"1.0","action":{"name":"submit","userMessage":"确认",
                 "surfaceId":"s1","sourceComponentId":"btn1","timestamp":"2026-01-01T00:00:00Z",
                 "context":{"form":{"email":"a@b.c"}}}}
                """, handler);
        assertThat(handler.routes).containsExactly("onAction");
        assertThat(handler.action.name()).isEqualTo("submit");
        assertThat(handler.action.context().at("/form/email").asText()).isEqualTo("a@b.c");
    }

    @Test
    void normalizationRepairsLlmOutputAndRejectsHallucinatedComponent() throws Exception {
        CatalogApi catalog = basicCatalog();

        // 大模型漏 createSurface 前导、漏 version、surfaceId 漂移——全部自动修复
        String raw = """
                [{"updateComponents":{"surfaceId":"drifted","components":[
                  {"id":"root","component":"Text","text":"hi"}]}}]
                """;
        List<NormalizationFix> fixes = new ArrayList<>();
        List<A2uiEnvelope> messages = OperationParser.parse(
                raw, "target-s1", catalog.id(), catalog.knownComponents(), fixes::add);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(CreateSurface.class);
        assertThat(((CreateSurface) messages.get(0)).surfaceId()).isEqualTo("target-s1");
        assertThat(((CreateSurface) messages.get(0)).catalogId()).contains(catalog.id());
        assertThat(fixes.stream().map(NormalizationFix::type))
                .contains(NormalizationFix.Type.INSERTED_CREATE_SURFACE);

        // 白名单外组件一律拒绝，不静默放行
        String hallucinated = """
                [{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
                  {"id":"x","component":"GhostWidget"}]}}]
                """;
        assertThatThrownBy(() -> OperationParser.parse(
                hallucinated, "s1", catalog.id(), catalog.knownComponents()))
                .isInstanceOf(A2uiValidationException.class);
    }

    @Test
    void nestedLogicChecksRoundTripStaysFast() throws Exception {
        CatalogApi catalog = basicCatalog();

        // 官方 conformance 中曾触发指数级求值的病态载荷（and/or/not 嵌套调用），
        // 内联以保持本测试自包含；经完整链路：LLM 响应解析 → 逐信封 schema 校验
        // → 结构化输出 schema 校验
        String llmOutput = """
                <a2ui-json>[{
                  "version":"1.0",
                  "updateComponents":{"surfaceId":"s1","components":[{
                    "id":"tf_complex","component":"TextField","label":"Secret Code",
                    "value":{"@path":"/formData/code"},
                    "@checks":[{"condition":{
                      "@call":"and","args":{"values":[
                        {"@call":"required","args":{"value":{"@path":"/formData/code"}}},
                        {"@call":"or","args":{"values":[
                          {"@call":"regex","args":{
                            "value":{"@path":"/formData/code"},"pattern":"^[A-Z]"}},
                          {"@call":"not","args":{"value":{
                            "@call":"regex","args":{
                              "value":{"@path":"/formData/code"},"pattern":"^[0-9]"}}}}
                        ]}}
                      ]}},
                      "message":"Code must start with letter or not start with number"}]
                  }]}
                }]</a2ui-json>
                """;
        List<ResponsePart> parts = new DirectJsonParser().parseResponse(llmOutput);
        List<A2uiEnvelope> messages = ((A2uiPart) parts.get(0)).a2ui();
        assertThat(messages).hasSize(1);

        long start = System.nanoTime();
        SpecSchemaValidator validator = SpecSchemaValidator.bundled();
        assertThat(validator.validateEnvelope(CODEC.encode(messages.get(0)))).isEmpty();
        assertThat(validate(CatalogToJsonSchema.generate(catalog),
                "[" + CODEC.encode(messages.get(0)) + "]")).isEmpty();
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        // 优化前仅此一条即 1502s（25 分钟）；若判别器前置改写退化会立刻超时失败
        assertThat(elapsedMs).as("nested function-call validation elapsed ms").isLessThan(2000);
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

    private static final class RecordingHandler implements RendererToAgentHandler {
        final List<String> routes = new ArrayList<>();
        Action action;

        @Override
        public void onAction(Action message) {
            routes.add("onAction");
            this.action = message;
        }

        @Override
        public void onCallAgentFunction(CallAgentFunction message) {
            routes.add("onCallAgentFunction");
        }

        @Override
        public void onRendererFunctionResponse(RendererFunctionResponseMessage message) {
            routes.add("onRendererFunctionResponse");
        }

        @Override
        public void onError(ErrorMessage message) {
            routes.add("onError");
        }
    }
}
