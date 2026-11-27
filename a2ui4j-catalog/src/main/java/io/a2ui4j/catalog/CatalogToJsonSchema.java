package io.a2ui4j.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.a2ui4j.core.spec.DiscriminatorChainRewriter;
import io.a2ui4j.core.spec.JavaCompatibleRegexFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 把 catalog 编译为自包含的 agent→renderer 消息流 JSON Schema，供宿主作为
 * LLM 结构化输出约束使用（如 AgentScope GenerateOptions 的 ResponseFormat）。
 * 白名单语义来自官方接线：信封 schema 的组件取值域引用
 * {@code catalog.json#/$defs/anyComponent}，函数调用引用
 * {@code catalog.json#/$defs/anyFunction}——给定 catalog 的
 * {@code $defs} + {@code components} + {@code functions} 三段内联并入信封
 * 内存副本后，schema 天然只允许该 catalog 白名单内的组件与函数。
 *
 * <p>产出形态是 {@code {"type":"array","minItems":1,"items":...}} 包装（结构化
 * 输出返回消息数组）；catalog 的 components/functions 两段必须位于包装文档
 * <b>根级</b>——catalog 定义内的 {@code #/components/X} 片段引用是文档根锚定的，
 * 嵌进 items 会解析失败。协议保留组件 Surface 定义在 common_types 中，不依赖
 * catalog，恒可用。
 *
 * <p>宿主若用 networknt 校验该 schema，需配套
 * {@link JavaCompatibleRegexFactory}（官方 schema 中的 XID 正则非 Java 兼容）。
 * 纯函数、零 LLM 调用；同输入产出确定性结果。
 */
public final class CatalogToJsonSchema {

    /** 包装文档中承载信封根（oneOf）的 $defs 键名。 */
    static final String ENVELOPE_DEF = "AgentToRendererEnvelope";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CatalogToJsonSchema() {
    }

    /** 编译给定 catalog 的结构化输出 schema。catalog 定义引用悬空等结构性问题在生成期即抛出（fail fast）。 */
    public static JsonNode generate(CatalogApi catalog) {
        ObjectNode envelope = (ObjectNode) readResource("/spec/v1_0/json/agent_to_renderer.json");
        ObjectNode common = (ObjectNode) readResource("/spec/v1_0/json/common_types.json");
        JsonNode catalogDoc = catalog.toJson();

        // $defs 链式合并：catalog → common → envelope；键冲突即拒绝（框架命名空间不被 catalog 覆盖）
        ObjectNode envelopeDefs = requireDefs(envelope, "agent_to_renderer.json");
        ObjectNode commonDefs = requireDefs(common, "common_types.json");
        ObjectNode catalogDefs = requireDefs(catalogDoc, "catalog");
        mergeDefs(catalogDefs, commonDefs);
        mergeDefs(commonDefs, envelopeDefs);

        // 信封根剥离 $schema/$id/$defs 后整体作为包装文档的一个命名 def
        envelope.remove("$schema");
        envelope.remove("$id");
        envelope.remove("$defs");

        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.put("type", "array");
        root.put("minItems", 1);
        root.putObject("items").put("$ref", "#/$defs/" + ENVELOPE_DEF);
        ObjectNode rootDefs = root.putObject("$defs");
        envelopeDefs.fields().forEachRemaining(entry -> rootDefs.set(entry.getKey(), entry.getValue()));
        if (rootDefs.has(ENVELOPE_DEF)) {
            throw new A2uiCatalogException("catalog $defs conflict with framework def: " + ENVELOPE_DEF);
        }
        rootDefs.set(ENVELOPE_DEF, envelope);
        // 片段引用根锚定：catalog 的 components/functions 必须并入包装文档根级
        mergeRootSection(catalogDoc, "components", root);
        mergeRootSection(catalogDoc, "functions", root);

        // 外部引用（catalog.json# / common_types.json#）改写为文档内 "#"——必须对
        // 组装完成的整个文档执行：信封根与 $defs（含 common_types 里指向 catalog
        // 的 FunctionCall 等）都要覆盖
        inlineExternalRefs(root);
        // 与逐信封校验共用同一改写：宽 oneOf 的函数分派前置为 if/then/else 链，
        // 避免深层嵌套函数调用在本 schema 的校验期指数级展开
        DiscriminatorChainRewriter.rewrite(root);

        // fail fast：结构问题（引用悬空、非法正则）在生成期暴露，而非宿主首次校验时
        SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                .regularExpressionFactory(new JavaCompatibleRegexFactory())
                .build();
        Schema compiled = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
                b -> b.schemaRegistryConfig(config)).getSchema(root);
        return compiled.getSchemaNode();
    }

    private static ObjectNode requireDefs(JsonNode document, String name) {
        JsonNode defs = document.get("$defs");
        if (defs == null || !defs.isObject()) {
            throw new A2uiCatalogException(name + " is missing $defs");
        }
        return (ObjectNode) defs;
    }

    private static void mergeDefs(ObjectNode fromDefs, ObjectNode intoDefs) {
        fromDefs.fields().forEachRemaining(entry -> {
            if (intoDefs.has(entry.getKey())) {
                throw new A2uiCatalogException("schema $defs conflict: " + entry.getKey());
            }
            intoDefs.set(entry.getKey(), entry.getValue());
        });
    }

    /** 把 from 的根级段整段并入 into；键已存在即冲突报错。 */
    private static void mergeRootSection(JsonNode from, String section, ObjectNode into) {
        JsonNode value = from.get(section);
        if (value == null || !value.isObject()) {
            throw new A2uiCatalogException("catalog is missing section: " + section);
        }
        if (into.has(section)) {
            throw new A2uiCatalogException("schema root section conflict: " + section);
        }
        into.set(section, value);
    }

    /** 把 "catalog.json#..." / "common_types.json#..." 形式的外部引用改写为文档内引用 "#..."。 */
    private static void inlineExternalRefs(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            JsonNode ref = obj.get("$ref");
            if (ref != null && ref.isTextual()) {
                String value = ref.asText();
                if (value.startsWith("catalog.json#") || value.startsWith("common_types.json#")) {
                    // indexOf('#') 截取的子串本身已以 '#' 开头，直接使用，勿再前置 '#'
                    obj.put("$ref", value.substring(value.indexOf('#')));
                }
            }
            obj.fields().forEachRemaining(entry -> inlineExternalRefs(entry.getValue()));
        } else if (node.isArray()) {
            node.forEach(CatalogToJsonSchema::inlineExternalRefs);
        }
    }

    private static JsonNode readResource(String resourcePath) {
        try (InputStream in = CatalogToJsonSchema.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new A2uiCatalogException("bundled schema missing: " + resourcePath);
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return MAPPER.readTree(reader);
            }
        } catch (IOException e) {
            throw new A2uiCatalogException("failed to read bundled schema: " + resourcePath, e);
        }
    }
}
