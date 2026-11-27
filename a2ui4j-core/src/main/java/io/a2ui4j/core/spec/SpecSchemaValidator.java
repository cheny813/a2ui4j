package io.a2ui4j.core.spec;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import io.a2ui4j.core.A2uiLimits;
import io.a2ui4j.core.A2uiValidationException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;

/**
 * 对 A2UI v1.0 线协议载荷执行官方 canonical schema 校验。
 *
 * <p>协议约束的全部语义来自捆绑的官方 schema（逐字节拷贝自上游规范，来源见资源
 * 目录内的 PROVENANCE.md），本类不复制任何协议语义；schema 的外部引用按其
 * canonical URI 预先注册，全程离线解析。实例线程安全：JsonSchema 与
 * JsonSchemaFactory 均可并发使用。
 */
public final class SpecSchemaValidator {

    private static final String BASE = "https://a2ui.org/specification/v1_0/";
    private static final Set<String> AGENT_KEYS = Set.of(
            "createSurface", "updateComponents", "updateDataModel", "deleteSurface",
            "callRendererFunction", "agentFunctionResponse");
    private static final Set<String> RENDERER_KEYS = Set.of(
            "action", "callAgentFunction", "rendererFunctionResponse", "error");

    private final Schema agentToRenderer;
    private final Schema rendererToAgent;
    private final A2uiLimits limits;

    private SpecSchemaValidator(Schema agentToRenderer, Schema rendererToAgent, A2uiLimits limits) {
        this.agentToRenderer = agentToRenderer;
        this.rendererToAgent = rendererToAgent;
        this.limits = limits;
    }

    /** 以默认防护上限构建，schema 从 classpath:/spec/v1_0/ 加载。 */
    public static SpecSchemaValidator bundled() {
        return bundled(A2uiLimits.defaults());
    }

    public static SpecSchemaValidator bundled(A2uiLimits limits) {
        return bundled(loadResource("/spec/v1_0/catalogs/basic/catalog.json"), limits);
    }

    /**
     * 以调用方提供的 catalog 构建校验器：信封 schema 的组件/函数白名单
     * （anyComponent / anyFunction）来自该 catalog 而非捆绑的 basic catalog。
     * 传入节点会被深拷贝，装配过程中的内存改写不影响调用方持有的文档。
     */
    public static SpecSchemaValidator bundled(JsonNode catalog, A2uiLimits limits) {
        // 校验器配置为注册表级（registry-wide）：正则适配与 format 断言对所有
        // 由该注册表产出的 schema 生效。
        SchemaRegistryConfig config = SchemaRegistryConfig.builder()
                .regularExpressionFactory(new JavaCompatibleRegexFactory())
                // 官方 runner（ajv + ajv-formats）把 format 当断言校验；2020-12 默认 format
                // 仅是注解，须显式开启，否则 catalog 函数参数里的 "format": "uri" 等约束失效
                .formatAssertionsEnabled(true)
                .build();
        SchemaRegistry registry = SchemaRegistry.withDefaultDialect(
                SpecificationVersion.DRAFT_2020_12, b -> b.schemaRegistryConfig(config));
        // 内联展开：catalog 的 $defs 并入 common_types，再并入各信封 schema，
        // 外部引用（"catalog.json#..." / "common_types.json#..."）统一改写为本地 "#"。
        // 注册表拿到的是完全自包含的 schema——不依赖外部引用解析（无懒加载、无网络路径）。
        // 磁盘上的 schema 文件保持逐字节不动，内联只发生在内存副本上。
        Schema agent = selfContainedSchema(registry, "agent_to_renderer.json", catalog.deepCopy());
        Schema renderer = selfContainedSchema(registry, "renderer_to_agent.json", catalog.deepCopy());
        return new SpecSchemaValidator(agent, renderer, limits);
    }

    /** 组装一份自包含的信封 schema：$defs 合并（catalog → common → 信封）+ 外部引用内联。 */
    private static Schema selfContainedSchema(SchemaRegistry registry,
            String envelopeFile, JsonNode catalog) {
        JsonNode common = loadResource("/spec/v1_0/json/common_types.json");
        JsonNode envelope = loadResource("/spec/v1_0/json/" + envelopeFile);
        // renderer_to_agent 的 body 内联于根 oneOf、本无 $defs 键——内存组装时补建空节点
        ensureDefs(common);
        ensureDefs(envelope);
        mergeDefs(catalog, (ObjectNode) common);
        mergeDefs(common, (ObjectNode) envelope);
        // basic catalog 的 $defs（anyComponent / anyFunction）用 "#/components/X"、
        // "#/functions/Y" 根级指针引用 catalog 自身的组件与函数段——这两段必须一并
        // 并入信封根，指针才能在合并后的文档内解析。信封根级未使用过这两个键，
        // 且它们对校验器只是未知关键字，不影响消息实例的校验语义。
        mergeRootSection(catalog, "components", (ObjectNode) envelope);
        mergeRootSection(catalog, "functions", (ObjectNode) envelope);
        inlineExternalRefs(envelope);
        DiscriminatorChainRewriter.rewrite(envelope);
        return registry.getSchema(SchemaLocation.of(BASE + envelopeFile), envelope);
    }

    /** 确保节点有可写的 $defs 对象；缺失时在内存副本上补建（磁盘文件不动）。 */
    private static void ensureDefs(JsonNode node) {
        if (!(node.get("$defs") instanceof ObjectNode)) {
            ((ObjectNode) node).putObject("$defs");
        }
    }

    /** 把 from 的 $defs 键并入 into；键冲突说明捆绑资产版本不兼容，立即暴露而非静默覆盖。 */
    private static void mergeDefs(JsonNode from, ObjectNode into) {
        JsonNode fromDefs = from.get("$defs");
        ObjectNode intoDefs = (ObjectNode) into.get("$defs");
        if (fromDefs == null || intoDefs == null) {
            throw new A2uiValidationException("bundled schema is missing $defs");
        }
        fromDefs.fields().forEachRemaining(entry -> {
            if (intoDefs.has(entry.getKey())) {
                throw new A2uiValidationException("schema $defs conflict: " + entry.getKey());
            }
            intoDefs.set(entry.getKey(), entry.getValue());
        });
    }

    /** 把 from 的根级段（如 catalog 的 components / functions）整段并入 into；键已存在即冲突报错。 */
    private static void mergeRootSection(JsonNode from, String section, ObjectNode into) {
        JsonNode value = from.get(section);
        if (value == null || !value.isObject()) {
            throw new A2uiValidationException("bundled catalog is missing section: " + section);
        }
        if (into.has(section)) {
            throw new A2uiValidationException("schema root section conflict: " + section);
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
            node.forEach(SpecSchemaValidator::inlineExternalRefs);
        }
    }

    /** 返回共用同一组已注册 schema、仅更换防护上限的新实例。 */
    public SpecSchemaValidator withLimits(A2uiLimits limits) {
        return new SpecSchemaValidator(agentToRenderer, rendererToAgent, limits);
    }

    /** 校验一个线协议信封（JSON 字符串）。超限防护先于 schema 校验执行。 */
    public List<ValidationIssue> validateEnvelope(String json) {
        if (json.getBytes(StandardCharsets.UTF_8).length > limits.maxBytes()) {
            throw new A2uiValidationException(
                    "payload exceeds maxBytes limit of " + limits.maxBytes() + " bytes");
        }
        JsonNode root = parse(json);
        return validateEnvelope(root);
    }

    /** 校验一个线协议信封（已解析的 JSON 树）。 */
    public List<ValidationIssue> validateEnvelope(JsonNode envelope) {
        if (envelope == null || !envelope.isObject()) {
            throw new A2uiValidationException("envelope must be a JSON object");
        }
        enforceComponentLimit(envelope);
        return validateWith(selectSchema(envelope), envelope);
    }

    /**
     * 按 Agent→Renderer 方向的信封 schema 校验，忽略体键自动路由——用于宿主
     * 已知消息方向（或按官方 conformance 语义对指定 schema 校验）的场景。
     */
    public List<ValidationIssue> validateAgentToRenderer(JsonNode envelope) {
        if (envelope == null || !envelope.isObject()) {
            throw new A2uiValidationException("envelope must be a JSON object");
        }
        enforceComponentLimit(envelope);
        return validateWith(agentToRenderer, envelope);
    }

    /** 按 Renderer→Agent 方向的信封 schema 校验，忽略体键自动路由。 */
    public List<ValidationIssue> validateRendererToAgent(JsonNode envelope) {
        if (envelope == null || !envelope.isObject()) {
            throw new A2uiValidationException("envelope must be a JSON object");
        }
        return validateWith(rendererToAgent, envelope);
    }

    private List<ValidationIssue> validateWith(Schema schema, JsonNode envelope) {
        List<Error> errors = schema.validate(envelope);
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

    // --- 内部实现 ---

    private static JsonNode loadResource(String resourcePath) {
        try (InputStream in = SpecSchemaValidator.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new A2uiValidationException("bundled schema missing: " + resourcePath);
            }
            return new ObjectMapper().readTree(in);
        } catch (JsonProcessingException e) {
            throw new A2uiValidationException("bundled schema is not valid JSON: " + resourcePath, e);
        } catch (IOException e) {
            throw new A2uiValidationException("failed to read bundled schema: " + resourcePath, e);
        }
    }

    private JsonNode parse(String json) {
        StreamReadConstraints constraints = StreamReadConstraints.builder()
                .maxNestingDepth(limits.maxJsonDepth())
                .build();
        JsonFactory jsonFactory = JsonFactory.builder()
                .streamReadConstraints(constraints)
                .build();
        ObjectMapper mapper = new ObjectMapper(jsonFactory);
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new A2uiValidationException("malformed JSON: " + e.getOriginalMessage(), e);
        }
    }

    private Schema selectSchema(JsonNode envelope) {
        List<String> names = new ArrayList<>();
        envelope.fieldNames().forEachRemaining(names::add);
        String bodyKey = names.stream().filter(n -> !n.equals("version")).findFirst().orElse(null);
        if (bodyKey != null && AGENT_KEYS.contains(bodyKey)) {
            return agentToRenderer;
        }
        if (bodyKey != null && RENDERER_KEYS.contains(bodyKey)) {
            return rendererToAgent;
        }
        throw new A2uiValidationException("cannot determine message direction from body key: " + bodyKey);
    }

    private void enforceComponentLimit(JsonNode envelope) {
        int[] count = {0};
        countComponents(envelope, count);
        if (count[0] > limits.maxComponents()) {
            throw new A2uiValidationException(
                    "payload exceeds maxComponents limit of " + limits.maxComponents() + " (found " + count[0] + ")");
        }
    }

    private void countComponents(JsonNode node, int[] count) {
        if (node.isObject()) {
            JsonNode components = node.get("components");
            if (components != null && components.isArray()) {
                count[0] += components.size();
            }
            node.forEach(child -> countComponents(child, count));
        } else if (node.isArray()) {
            node.forEach(child -> countComponents(child, count));
        }
    }
}
