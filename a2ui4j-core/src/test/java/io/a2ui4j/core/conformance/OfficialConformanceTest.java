package io.a2ui4j.core.conformance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.a2ui4j.core.A2uiLimits;
import io.a2ui4j.core.spec.JavaCompatibleRegexFactory;
import io.a2ui4j.core.spec.SpecSchemaValidator;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 官方 conformance 用例交叉验证：逐条重放上游 specification/v1_0/test/cases
 * 下的全部用例，按上游 runner 的语义（对目标 schema 做纯 JSON Schema 校验，
 * 用例声明的 catalog 决定组件/函数白名单）断言上游标注的 valid 期望。
 *
 * <p>用例文件与 catalog 逐字节来自上游（见本目录 PROVENANCE.md）；本测试不
 * 覆盖任何上游断言语义，只做等价重放——任何失败都意味着 a2ui4j 捆绑的官方
 * schema 或校验装配与官方行为存在偏差。
 */
class OfficialConformanceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CASES_DIR = "/spec/v1_0/test/cases";
    private static final Set<String> ENVELOPE_SCHEMAS =
            Set.of("agent_to_renderer.json", "renderer_to_agent.json");

    /** 单个用例的判定器：isValid 对应上游 runner 的 ajv 校验结果。 */
    private interface ConformanceValidator {
        boolean isValid(JsonNode data);
    }

    @Test
    void allOfficialConformanceCasesPass() throws Exception {
        List<String> failures = new ArrayList<>();
        int total = 0;
        // 校验器按 (schema, catalog) 缓存：信封 schema 装配含全量 $defs 内联与编译，
        // 逐 suite 重建是纯浪费（17 个 suite 实际只有 6 个不同组合）
        Map<String, ConformanceValidator> cache = new HashMap<>();
        for (File suiteFile : caseFiles()) {
            JsonNode suite = MAPPER.readTree(suiteFile);
            String schemaName = suite.path("schema").asText("agent_to_renderer.json");
            ConformanceValidator validator = cache.computeIfAbsent(
                    validatorKey(schemaName, suite), key -> validatorFor(schemaName, catalogFor(suite)));
            for (JsonNode testCase : suite.path("tests")) {
                String description = testCase.path("description").asText();
                total++;
                boolean expected = testCase.path("valid").asBoolean(true);
                boolean actual = validator.isValid(testCase.get("data"));
                if (actual != expected) {
                    failures.add(suiteFile.getName() + " / " + description
                            + " (expected valid=" + expected + ", got " + actual + ")");
                }
            }
        }
        assertThat(total).as("replayed official cases").isGreaterThanOrEqualTo(170);
        assertThat(failures).as("failing conformance cases").isEmpty();
    }

    private static String validatorKey(String schemaName, JsonNode suite) {
        return schemaName + "#" + suite.path("catalog").asText("basic");
    }

    /** 用例目录直接从 classpath 枚举；资产缺失时用例计数断言会让测试响亮失败。 */
    private static List<File> caseFiles() throws IOException {
        var url = OfficialConformanceTest.class.getResource(CASES_DIR);
        assertThat(url).as("bundled official case directory " + CASES_DIR).isNotNull();
        File[] files = Path.of(URI.create(url.toString())).toFile().listFiles(
                (dir, name) -> name.endsWith(".json"));
        assertThat(files).as("bundled official case files").isNotNull().isNotEmpty();
        List<File> sorted = new ArrayList<>(List.of(files));
        sorted.sort(File::compareTo);
        return sorted;
    }

    /** 用例声明的 catalog 决定信封校验白名单；未声明时上游 runner 默认用 basic catalog。 */
    private static JsonNode catalogFor(JsonNode suite) {
        String catalogFile = suite.path("catalog").asText(null);
        String resource = catalogFile == null
                ? "/spec/v1_0/catalogs/basic/catalog.json"
                : "/spec/v1_0/test/" + catalogFile;
        return read(resource);
    }

    private static ConformanceValidator validatorFor(String schemaName, JsonNode catalog) {
        if (ENVELOPE_SCHEMAS.contains(schemaName)) {
            SpecSchemaValidator validator =
                    SpecSchemaValidator.bundled(catalog, A2uiLimits.defaults());
            // 官方 runner 按用例声明的 schema 校验（不做体键自动路由）：
            // 声明为 renderer_to_agent.json 的 updateDataModel 等方向不符消息必须被拒
            boolean agentToRenderer = schemaName.equals("agent_to_renderer.json");
            return agentToRenderer
                    ? data -> validator.validateAgentToRenderer(data).isEmpty()
                    : data -> validator.validateRendererToAgent(data).isEmpty();
        }
        Schema schema = switch (schemaName) {
            case "catalog_definition.json" -> catalogDefinitionSchema();
            case "agent_capabilities.json" ->
                    compile(read("/spec/v1_0/json/agent_capabilities.json"));
            default -> throw new IllegalStateException(
                    "unsupported conformance target: " + schemaName);
        };
        return data -> schema.validate(data).isEmpty();
    }

    /**
     * catalog_definition 校验器：common_types 的 $defs 并入 + 外部引用内联，
     * 与捆绑 schema 的自包含装配语义一致；仅在测试作用域重建，不依赖 catalog 模块。
     */
    private static Schema catalogDefinitionSchema() {
        JsonNode definition = read("/spec/v1_0/json/catalog_definition.json");
        JsonNode common = read("/spec/v1_0/json/common_types.json");
        if (!(definition.get("$defs") instanceof ObjectNode defNode)
                || !(common.get("$defs") instanceof ObjectNode commonNode)) {
            throw new IllegalStateException("official schema is missing $defs");
        }
        commonNode.fields().forEachRemaining(entry -> {
            if (defNode.has(entry.getKey())) {
                throw new IllegalStateException("schema $defs conflict: " + entry.getKey());
            }
            defNode.set(entry.getKey(), entry.getValue());
        });
        inlineCommonTypeRefs(definition);
        return compile(definition);
    }

    /** 把 "common_types.json#..." 形式的外部引用改写为文档内引用 "#..."。 */
    private static void inlineCommonTypeRefs(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            var ref = obj.get("$ref");
            if (ref != null && ref.isTextual() && ref.asText().startsWith("common_types.json#")) {
                obj.put("$ref", ref.asText().substring(ref.asText().indexOf('#')));
            }
            obj.fields().forEachRemaining(entry -> inlineCommonTypeRefs(entry.getValue()));
        } else if (node.isArray()) {
            node.forEach(OfficialConformanceTest::inlineCommonTypeRefs);
        }
    }

    private static Schema compile(JsonNode schemaNode) {
        SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                .regularExpressionFactory(new JavaCompatibleRegexFactory())
                .build();
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
                b -> b.schemaRegistryConfig(config)).getSchema(schemaNode);
    }

    private static JsonNode read(String resourcePath) {
        try (InputStream in = OfficialConformanceTest.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("bundled resource not found: " + resourcePath);
            }
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("failed to read bundled resource: " + resourcePath, e);
        }
    }
}
