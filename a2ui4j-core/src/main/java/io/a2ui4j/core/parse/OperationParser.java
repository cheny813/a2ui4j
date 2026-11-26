package io.a2ui4j.core.parse;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.codec.A2uiCodec;
import io.a2ui4j.core.message.AgentToRendererMessage;
import io.a2ui4j.core.message.A2uiEnvelope;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 大模型原始操作输出的统一解析入口：normalize 修复 + 组件白名单拦截 + 严格结构绑定。
 *
 * <p>大模型输出的已知缺陷模式：丢 createSurface 前导、surfaceId 漂移、幻觉 catalog 外
 * 组件名、漏 version 字段。解析器在 JSON 层先做结构性修复，再绑定到类型化消息，任何
 * 无法修复的问题（尤其白名单外的组件名）一律抛 {@link A2uiValidationException} 拦截，
 * 绝不静默放行；所有修复动作通过 {@link NormalizationListener} 回调暴露给宿主，保证可观测。
 *
 * <p>输入格式支持 JSON 数组或 JSONL（每行一个信封）。输出只允许 agent→renderer 方向的
 * 消息——本类是大模型操作输出的入口，渲染端回传消息不属于此链路。
 */
public final class OperationParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String VERSION = "1.0";
    /** 协议保留组件：允许出现在 createSurface 内联组件中，不要求进入 catalog 白名单。 */
    private static final String SURFACE_COMPONENT = "Surface";
    /** agent→renderer 各 body 中携带 surfaceId 的消息键。 */
    private static final Set<String> AGENT_BODIES_WITH_SURFACE_ID = Set.of(
            "createSurface", "updateComponents", "updateDataModel", "deleteSurface", "callRendererFunction");
    private static final Set<String> RENDERER_BODY_KEYS = Set.of(
            "action", "callAgentFunction", "rendererFunctionResponse", "error");

    private OperationParser() {
    }

    /** 便捷重载：不关心修复动作时使用，观测回调为空。 */
    public static List<A2uiEnvelope> parse(String rawJson, String surfaceId, String catalogId,
            Set<String> knownComponents) {
        return parse(rawJson, surfaceId, catalogId, knownComponents, null);
    }

    /**
     * 解析并修复大模型原始输出。
     *
     * @param rawJson         大模型原始输出（JSON 数组或 JSONL）
     * @param surfaceId       目标 surfaceId，漂移一律重写为此值；同时是补入前导的身份
     * @param catalogId       目标 catalogId；为 null 时不动 createSurface 的 catalogId
     * @param knownComponents catalog 组件白名单；为 null 时跳过白名单检查（宿主自行担保）
     * @param listener        修复动作回调；为 null 时不观测
     * @return 修复后的类型化 agent→renderer 消息序列
     * @throws A2uiValidationException 白名单外的组件名、渲染端方向消息、结构非法等问题
     */
    public static List<A2uiEnvelope> parse(String rawJson, String surfaceId, String catalogId,
            Set<String> knownComponents, NormalizationListener listener) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new A2uiValidationException("raw operations payload is empty");
        }
        if (surfaceId == null || surfaceId.isBlank()) {
            throw new A2uiValidationException("target surfaceId is required");
        }
        List<JsonNode> envelopes = readEnvelopes(rawJson);
        for (int i = 0; i < envelopes.size(); i++) {
            repairEnvelope(envelopes.get(i), surfaceId, catalogId, listener, i);
        }
        if (envelopes.stream().noneMatch(node -> node.has("createSurface"))) {
            envelopes.add(0, preamble(surfaceId, catalogId));
            report(listener, new NormalizationFix(
                    NormalizationFix.Type.INSERTED_CREATE_SURFACE, 0, "surfaceId=" + surfaceId));
        }
        checkComponentWhitelist(envelopes, knownComponents);
        A2uiCodec codec = new A2uiCodec();
        List<A2uiEnvelope> out = new ArrayList<>(envelopes.size());
        for (int i = 0; i < envelopes.size(); i++) {
            A2uiEnvelope bound = codec.decode(envelopes.get(i).toString());
            if (!(bound instanceof AgentToRendererMessage)) {
                throw new A2uiValidationException(
                        "operations output must only contain agent-to-renderer messages, found "
                                + bound.getClass().getSimpleName() + " at index " + i);
            }
            out.add(bound);
        }
        return out;
    }

    // --- 输入读取 ---

    /** 读取 JSON 数组或 JSONL 形式的信封集合，每个元素必须是 JSON 对象。 */
    private static List<JsonNode> readEnvelopes(String rawJson) {
        String trimmed = rawJson.strip();
        List<JsonNode> out = new ArrayList<>();
        try {
            if (trimmed.startsWith("[")) {
                JsonNode array = MAPPER.readTree(trimmed);
                if (!array.isArray()) {
                    throw new A2uiValidationException("operations payload must be a JSON array or JSONL");
                }
                array.forEach(out::add);
                return out;
            }
            for (String line : trimmed.split("\\R")) {
                if (!line.isBlank()) {
                    out.add(MAPPER.readTree(line));
                }
            }
            return out;
        } catch (JsonProcessingException e) {
            throw new A2uiValidationException("malformed JSON in operations payload: " + e.getOriginalMessage(), e);
        }
    }

    // --- 结构修复 ---

    /** 对单个信封做结构性修复：补 version、重写漂移身份、拒绝渲染端方向 body。 */
    private static void repairEnvelope(JsonNode envelope, String surfaceId, String catalogId,
            NormalizationListener listener, int index) {
        if (envelope == null || !envelope.isObject()) {
            throw new A2uiValidationException("each operation must be a JSON object, got index " + index);
        }
        JsonNode version = envelope.get("version");
        if (version == null || !VERSION.equals(version.asText())) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) envelope).put("version", VERSION);
            report(listener, new NormalizationFix(
                    NormalizationFix.Type.REPAIRED_VERSION, index,
                    version == null ? "version was missing" : "version \"" + version.asText() + "\" -> \"1.0\""));
        }
        String bodyKey = bodyKeyOf(envelope, index);
        if (RENDERER_BODY_KEYS.contains(bodyKey)) {
            throw new A2uiValidationException(
                    "operations output must only contain agent-to-renderer messages, found \"" + bodyKey
                            + "\" at index " + index);
        }
        com.fasterxml.jackson.databind.node.ObjectNode body = (com.fasterxml.jackson.databind.node.ObjectNode)
                envelope.get(bodyKey);
        JsonNode driftedSurfaceId = body.get("surfaceId");
        if (AGENT_BODIES_WITH_SURFACE_ID.contains(bodyKey) && driftedSurfaceId != null
                && driftedSurfaceId.isTextual() && !surfaceId.equals(driftedSurfaceId.asText())) {
            body.put("surfaceId", surfaceId);
            report(listener, new NormalizationFix(
                    NormalizationFix.Type.REWROTE_SURFACE_ID, index,
                    "surfaceId \"" + driftedSurfaceId.asText() + "\" -> \"" + surfaceId + "\""));
        }
        if ("createSurface".equals(bodyKey) && catalogId != null) {
            JsonNode driftedCatalogId = body.get("catalogId");
            if (driftedCatalogId == null || !catalogId.equals(driftedCatalogId.asText())) {
                body.put("catalogId", catalogId);
                report(listener, new NormalizationFix(
                        NormalizationFix.Type.REWROTE_CATALOG_ID, index,
                        "catalogId " + (driftedCatalogId == null ? "was missing"
                                : "\"" + driftedCatalogId.asText() + "\"") + " -> \"" + catalogId + "\""));
            }
        }
    }

    /** 取信封中除 version 外的唯一 body 键；键数不符合协议形态时直接报错。 */
    private static String bodyKeyOf(JsonNode envelope, int index) {
        List<String> keys = new ArrayList<>();
        envelope.fieldNames().forEachRemaining(name -> {
            if (!name.equals("version")) {
                keys.add(name);
            }
        });
        if (keys.size() != 1) {
            throw new A2uiValidationException(
                    "each operation must carry exactly one body key besides version, got " + keys
                            + " at index " + index);
        }
        return keys.get(0);
    }

    /** 按目标身份构造 createSurface 前导信封。 */
    private static com.fasterxml.jackson.databind.node.ObjectNode preamble(String surfaceId, String catalogId) {
        com.fasterxml.jackson.databind.node.ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("version", VERSION);
        com.fasterxml.jackson.databind.node.ObjectNode body = envelope.putObject("createSurface");
        body.put("surfaceId", surfaceId);
        if (catalogId != null) {
            body.put("catalogId", catalogId);
        }
        return envelope;
    }

    // --- 白名单拦截 ---

    /**
     * 拦截 catalog 外的组件名。协议保留组件 {@code Surface} 恒放行——它不出现在任何
     * catalog 的组件映射里，但 createSurface 内联组件中合法存在。
     */
    private static void checkComponentWhitelist(List<JsonNode> envelopes, Set<String> knownComponents) {
        if (knownComponents == null) {
            return;
        }
        List<String> offenders = new ArrayList<>();
        for (JsonNode envelope : envelopes) {
            String bodyKey = bodyKeyOf(envelope, -1);
            JsonNode components = envelope.get(bodyKey).get("components");
            if (components == null || !components.isArray()) {
                continue;
            }
            for (JsonNode component : components) {
                JsonNode name = component.get("component");
                if (name == null || !name.isTextual()) {
                    continue;
                }
                String value = name.asText();
                if (!knownComponents.contains(value) && !SURFACE_COMPONENT.equals(value)) {
                    offenders.add(value);
                }
            }
        }
        if (!offenders.isEmpty()) {
            throw new A2uiValidationException(
                    "component(s) " + offenders + " are not in the catalog whitelist; "
                            + "hallucinated component names are rejected, never silently accepted");
        }
    }

    private static void report(NormalizationListener listener, NormalizationFix fix) {
        if (listener != null) {
            listener.onFix(fix);
        }
    }
}
