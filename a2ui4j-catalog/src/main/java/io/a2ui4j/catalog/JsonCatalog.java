package io.a2ui4j.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.a2ui4j.core.spec.JavaCompatibleRegexFactory;
import io.a2ui4j.core.spec.ValidationIssue;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 从 JSON 文档加载、并经捆绑的官方 catalog_definition.json schema 校验的
 * catalog 实现。加载即校验：缺失 catalogId、缺
 * {@code $defs.anyComponent/anyFunction} 或组件/函数定义不合规即拒绝加载，
 * 异常携带字段级错误明细（instancePath 指向违规位置）。
 *
 * <p>官方 schema 的外部引用（common_types.json 的 $defs.Extensions）按内联
 * 展开策略在内存副本上合并，磁盘 schema 资产保持逐字节不动，零网络路径。
 * 实例线程安全：加载产物全部为不可变视图。
 */
public final class JsonCatalog implements CatalogApi {

    /** 官方 schema 声明的 protocolVersion 缺省语义（description：Defaults to '0.9'）。 */
    private static final String DEFAULT_PROTOCOL_VERSION = "0.9";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Schema DEFINITION_SCHEMA = buildDefinitionSchema();

    private final JsonNode document;
    private final Map<String, JsonNode> components;
    private final Map<String, JsonNode> functions;

    private JsonCatalog(JsonNode document) {
        this.document = document;
        this.components = readOnlySection(document.get("components"));
        this.functions = readOnlySection(document.get("functions"));
    }

    /** 从文件加载并校验。文件不可读或 JSON 非法按 CATALOG_ERROR 拒绝。 */
    public static JsonCatalog load(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return load(MAPPER.readTree(reader));
        } catch (IOException e) {
            throw new A2uiCatalogException("cannot read catalog file " + file + ": " + e.getMessage(), e);
        }
    }

    /** 从已解析的 JSON 文档加载并校验；校验失败抛出携带字段级明细的 A2uiCatalogException。 */
    public static JsonCatalog load(JsonNode document) {
        if (document == null || !document.isObject()) {
            throw new A2uiCatalogException("catalog document must be a JSON object");
        }
        List<ValidationIssue> issues = validate(document);
        if (!issues.isEmpty()) {
            throw new A2uiCatalogException(
                    "catalog document rejected by official catalog_definition schema ("
                            + issues.size() + " issue(s)): " + summarize(issues),
                    issues);
        }
        return new JsonCatalog(document);
    }

    private static List<ValidationIssue> validate(JsonNode document) {
        List<Error> errors = DEFINITION_SCHEMA.validate(document);
        List<ValidationIssue> issues = new ArrayList<>();
        for (Error error : errors) {
            issues.add(new ValidationIssue(
                    error.getInstanceLocation().toString(),
                    error.getMessage(),
                    error.getSchemaLocation().toString()));
        }
        issues.sort(Comparator.comparing(ValidationIssue::instancePath));
        return List.copyOf(issues);
    }

    private static String summarize(List<ValidationIssue> issues) {
        return issues.stream()
                .map(issue -> issue.instancePath() + " " + issue.message())
                .collect(java.util.stream.Collectors.joining("; "));
    }

    /**
     * 组装自包含的 catalog_definition schema：common_types 的 $defs 并入
     * catalog_definition，外部引用改写为文档内引用。官方 schema 中的
     * {@code $ref: https://json-schema.org/draft/2020-12/schema}（元模式引用，
     * 约束 anyComponent/anyFunction 必须是合法 JSON Schema）交由校验器按内置
     * 元模式解析。
     */
    private static Schema buildDefinitionSchema() {
        JsonNode definition = readResource("/spec/v1_0/json/catalog_definition.json");
        JsonNode common = readResource("/spec/v1_0/json/common_types.json");
        if (!(definition.get("$defs") instanceof ObjectNode defs)) {
            throw new A2uiCatalogException("bundled catalog_definition.json is missing $defs");
        }
        JsonNode commonDefs = common.get("$defs");
        if (commonDefs == null || !commonDefs.isObject()) {
            throw new A2uiCatalogException("bundled common_types.json is missing $defs");
        }
        commonDefs.fields().forEachRemaining(entry -> {
            if (defs.has(entry.getKey())) {
                throw new A2uiCatalogException("bundled schema $defs conflict: " + entry.getKey());
            }
            defs.set(entry.getKey(), entry.getValue());
        });
        inlineExternalRefs(definition);
        SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                .regularExpressionFactory(new JavaCompatibleRegexFactory())
                .build();
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
                b -> b.schemaRegistryConfig(config)).getSchema(definition);
    }

    /** 把 "common_types.json#..." 形式的外部引用改写为文档内引用 "#..."。 */
    private static void inlineExternalRefs(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            JsonNode ref = obj.get("$ref");
            if (ref != null && ref.isTextual()) {
                String value = ref.asText();
                if (value.startsWith("common_types.json#")) {
                    // indexOf('#') 截取的子串本身已以 '#' 开头，直接使用，勿再前置 '#'
                    obj.put("$ref", value.substring(value.indexOf('#')));
                }
            }
            obj.fields().forEachRemaining(entry -> inlineExternalRefs(entry.getValue()));
        } else if (node.isArray()) {
            node.forEach(JsonCatalog::inlineExternalRefs);
        }
    }

    private static JsonNode readResource(String resourcePath) {
        try (InputStream in = JsonCatalog.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new A2uiCatalogException("bundled schema missing: " + resourcePath);
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return MAPPER.readTree(reader);
            }
        } catch (JsonProcessingException e) {
            throw new A2uiCatalogException("bundled schema is not valid JSON: " + resourcePath, e);
        } catch (IOException e) {
            throw new A2uiCatalogException("failed to read bundled schema: " + resourcePath, e);
        }
    }

    private static Map<String, JsonNode> readOnlySection(JsonNode section) {
        if (section == null || !section.isObject()) {
            return Map.of();
        }
        Map<String, JsonNode> map = new LinkedHashMap<>();
        section.fields().forEachRemaining(entry -> map.put(entry.getKey(), entry.getValue()));
        return Collections.unmodifiableMap(map);
    }

    // --- CatalogApi 实现 ---

    @Override
    public String id() {
        return document.path("catalogId").asText();
    }

    @Override
    public String protocolVersion() {
        JsonNode version = document.get("protocolVersion");
        return version != null && version.isTextual() ? version.asText() : DEFAULT_PROTOCOL_VERSION;
    }

    @Override
    public JsonNode toJson() {
        return document.deepCopy();
    }

    @Override
    public Map<String, JsonNode> components() {
        return components;
    }

    @Override
    public Map<String, JsonNode> functions() {
        return functions;
    }

    @Override
    public String instructions() {
        JsonNode instructions = document.get("instructions");
        return instructions != null && instructions.isTextual() ? instructions.asText() : null;
    }

    @Override
    public Set<String> knownComponents() {
        return Set.copyOf(components.keySet());
    }
}
