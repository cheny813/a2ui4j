package io.a2ui4j.core.codec;

import static io.a2ui4j.core.codec.JsonReading.requireString;
import static io.a2ui4j.core.codec.JsonReading.requireStringOrNull;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.Action;
import io.a2ui4j.core.message.AgentFunctionResponse;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.message.CallAgentFunction;
import io.a2ui4j.core.message.CallRendererFunction;
import io.a2ui4j.core.message.Component;
import io.a2ui4j.core.message.CreateSurface;
import io.a2ui4j.core.message.DeleteSurface;
import io.a2ui4j.core.message.ErrorMessage;
import io.a2ui4j.core.message.FunctionCall;
import io.a2ui4j.core.message.FunctionResponse;
import io.a2ui4j.core.message.RendererFunctionResponseMessage;
import io.a2ui4j.core.message.UpdateComponents;
import io.a2ui4j.core.message.UpdateDataModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 在 A2UI v1.0 线协议载荷与类型化消息模型之间双向绑定。
 *
 * <p>绑定是严格的：信封必须携带 "version" 加恰好一个已知 body 键，body 字段遵循
 * schema 的 required / additionalProperties 规则。对捆绑的官方 canonical schema 做完整
 * JSON Schema 校验由校验器叠加承担，并保持协议事实的唯一来源地位——本编解码器
 * 只负责结构绑定，不新增任何协议语义。
 */
public final class A2uiCodec {

    private static final String VERSION = "1.0";
    private static final Set<String> AGENT_KEYS = Set.of(
            "createSurface", "updateComponents", "updateDataModel", "deleteSurface",
            "callRendererFunction", "agentFunctionResponse");
    private static final Set<String> RENDERER_KEYS = Set.of(
            "action", "callAgentFunction", "rendererFunctionResponse", "error");

    /**
     * 各消息 body 允许的键集合，逐字对应 schema 的 additionalProperties:false。
     * "error" body 豁免：其通用形态显式允许携带额外属性。
     */
    private static final Map<String, Set<String>> ALLOWED_BODY_KEYS = Map.ofEntries(
            Map.entry("createSurface", Set.of("surfaceId", "catalogId", "sendDataModel", "components", "dataModel", "metadata")),
            Map.entry("updateComponents", Set.of("surfaceId", "components")),
            Map.entry("updateDataModel", Set.of("surfaceId", "path", "value")),
            Map.entry("deleteSurface", Set.of("surfaceId")),
            Map.entry("callRendererFunction", Set.of("surfaceId", "functionCallId", "callFunction")),
            Map.entry("agentFunctionResponse", Set.of("functionCallId", "value", "error")),
            Map.entry("action", Set.of("name", "userMessage", "surfaceId", "sourceComponentId", "timestamp", "context", "metadata")),
            Map.entry("callAgentFunction", Set.of("surfaceId", "functionCallId", "callFunction")),
            Map.entry("rendererFunctionResponse", Set.of("functionCallId", "value", "error")),
            Map.entry("error", Set.of("code", "surfaceId", "functionCallId", "path", "message")));

    private final ObjectMapper mapper = new ObjectMapper();

    /** 将单个 JSON 对象（一个信封）绑定到类型化消息。 */
    public A2uiEnvelope decode(String json) {
        JsonNode root = parse(json);
        return bindEnvelope(root);
    }

    /** 接受 JSONL 流（每行一个信封）或 JSON 数组形式的信封集合。 */
    public List<A2uiEnvelope> decodeAll(String jsonlOrArray) {
        String trimmed = jsonlOrArray.strip();
        if (trimmed.startsWith("[")) {
            JsonNode array = parse(trimmed);
            if (!array.isArray()) {
                throw new A2uiValidationException("expected a JSON array");
            }
            List<A2uiEnvelope> out = new ArrayList<>();
            for (JsonNode item : array) {
                out.add(bindEnvelope(item));
            }
            return out;
        }
        List<A2uiEnvelope> out = new ArrayList<>();
        for (String line : trimmed.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            out.add(bindEnvelope(parse(line)));
        }
        return out;
    }

    /** 确定性编码：version 在前，随后是 body 键，body 字段按 schema 字段序输出。 */
    public String encode(A2uiEnvelope message) {
        ObjectNode root = mapper.createObjectNode();
        root.put("version", VERSION);
        if (message instanceof CreateSurface m) {
            ObjectNode body = root.putObject("createSurface");
            body.put("surfaceId", m.surfaceId());
            putIfNotNull(body, "catalogId", m.catalogId());
            if (m.sendDataModel() != null) {
                body.put("sendDataModel", m.sendDataModel());
            }
            if (m.components() != null) {
                body.set("components", componentsNode(m.components()));
            }
            if (m.dataModel() != null) {
                body.set("dataModel", m.dataModel());
            }
            if (m.metadata() != null) {
                body.set("metadata", m.metadata());
            }
        } else if (message instanceof UpdateComponents m) {
            ObjectNode body = root.putObject("updateComponents");
            body.put("surfaceId", m.surfaceId());
            body.set("components", componentsNode(m.components()));
        } else if (message instanceof UpdateDataModel m) {
            ObjectNode body = root.putObject("updateDataModel");
            body.put("surfaceId", m.surfaceId());
            if (m.path() != null) {
                body.put("path", m.path());
            }
            body.set("value", m.value() != null ? m.value() : mapper.nullNode());
        } else if (message instanceof DeleteSurface m) {
            root.putObject("deleteSurface").put("surfaceId", m.surfaceId());
        } else if (message instanceof CallRendererFunction m) {
            ObjectNode body = root.putObject("callRendererFunction");
            if (m.surfaceId() != null) {
                body.put("surfaceId", m.surfaceId());
            }
            body.put("functionCallId", m.functionCallId());
            body.set("callFunction", functionCallNode(m.callFunction()));
        } else if (message instanceof AgentFunctionResponse m) {
            root.set("agentFunctionResponse", functionResponseNode(m.response()));
        } else if (message instanceof Action m) {
            ObjectNode body = root.putObject("action");
            body.put("name", m.name());
            putIfNotNull(body, "userMessage", m.userMessage());
            body.put("surfaceId", m.surfaceId());
            body.put("sourceComponentId", m.sourceComponentId());
            body.put("timestamp", m.timestamp());
            body.set("context", m.context() != null ? m.context() : mapper.createObjectNode());
            if (m.metadata() != null) {
                body.set("metadata", m.metadata());
            }
        } else if (message instanceof CallAgentFunction m) {
            ObjectNode body = root.putObject("callAgentFunction");
            body.put("surfaceId", m.surfaceId());
            body.put("functionCallId", m.functionCallId());
            body.set("callFunction", functionCallNode(m.callFunction()));
        } else if (message instanceof RendererFunctionResponseMessage m) {
            root.set("rendererFunctionResponse", functionResponseNode(m.response()));
        } else if (message instanceof ErrorMessage m) {
            ObjectNode body = root.putObject("error");
            body.put("code", m.code());
            if (m.surfaceId() != null) {
                body.put("surfaceId", m.surfaceId());
            }
            if (m.functionCallId() != null) {
                body.put("functionCallId", m.functionCallId());
            }
            if (m.path() != null) {
                body.put("path", m.path());
            }
            body.put("message", m.message());
        } else {
            throw new A2uiValidationException("unsupported message type: " + message.getClass().getName());
        }
        return root.toString();
    }

    // --- 绑定 ---

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new A2uiValidationException("malformed JSON: " + e.getOriginalMessage(), e);
        }
    }

    private A2uiEnvelope bindEnvelope(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new A2uiValidationException("envelope must be a JSON object");
        }
        ObjectNode obj = (ObjectNode) root;
        List<String> names = new ArrayList<>();
        obj.fieldNames().forEachRemaining(names::add);
        if (names.size() != 2) {
            throw new A2uiValidationException(
                    "envelope must carry exactly two properties (version + one body key), got " + names);
        }
        JsonNode version = obj.get("version");
        if (version == null || !version.isTextual() || !VERSION.equals(version.asText())) {
            throw new A2uiValidationException("envelope version must be the string \"1.0\"");
        }
        String bodyKey = names.get(0).equals("version") ? names.get(1) : names.get(0);
        JsonNode body = obj.get(bodyKey);
        if (body == null || !body.isObject()) {
            throw new A2uiValidationException("body \"" + bodyKey + "\" must be a JSON object");
        }
        if (AGENT_KEYS.contains(bodyKey)) {
            assertAllowedKeys(bodyKey, body);
            return bindAgentToRenderer(bodyKey, body);
        }
        if (RENDERER_KEYS.contains(bodyKey)) {
            if (!bodyKey.equals("error")) {
                assertAllowedKeys(bodyKey, body);
            }
            return bindRendererToAgent(bodyKey, body);
        }
        throw new A2uiValidationException("unknown body key: " + bodyKey);
    }

    private A2uiEnvelope bindAgentToRenderer(String key, JsonNode body) {
        return switch (key) {
            case "createSurface" -> new CreateSurface(VERSION,
                    requireString(body, "surfaceId"),
                    requireStringOrNull(body, "catalogId"),
                    body.has("sendDataModel") ? body.get("sendDataModel").asBoolean() : null,
                    body.has("components") ? bindComponents(body.get("components")) : null,
                    body.get("dataModel"),
                    body.get("metadata"));
            case "updateComponents" -> new UpdateComponents(VERSION,
                    requireString(body, "surfaceId"),
                    bindComponents(requireArray(body, "components")));
            case "updateDataModel" -> new UpdateDataModel(VERSION,
                    requireString(body, "surfaceId"),
                    requireStringOrNull(body, "path"),
                    body.has("value") ? body.get("value") : null);
            case "deleteSurface" -> new DeleteSurface(VERSION, requireString(body, "surfaceId"));
            case "callRendererFunction" -> new CallRendererFunction(VERSION,
                    requireStringOrNull(body, "surfaceId"),
                    requireString(body, "functionCallId"),
                    bindFunctionCall(body.get("callFunction")));
            case "agentFunctionResponse" -> new AgentFunctionResponse(VERSION,
                    bindFunctionResponse(body));
            default -> throw new A2uiValidationException("unknown body key: " + key);
        };
    }

    private A2uiEnvelope bindRendererToAgent(String key, JsonNode body) {
        return switch (key) {
            case "action" -> new Action(VERSION,
                    requireString(body, "name"),
                    requireStringOrNull(body, "userMessage"),
                    requireString(body, "surfaceId"),
                    requireString(body, "sourceComponentId"),
                    requireString(body, "timestamp"),
                    body.get("context"),
                    body.get("metadata"));
            case "callAgentFunction" -> new CallAgentFunction(VERSION,
                    requireString(body, "surfaceId"),
                    requireString(body, "functionCallId"),
                    bindFunctionCall(body.get("callFunction")));
            case "rendererFunctionResponse" -> new RendererFunctionResponseMessage(VERSION,
                    bindFunctionResponse(body));
            case "error" -> new ErrorMessage(VERSION,
                    requireString(body, "code"),
                    requireStringOrNull(body, "surfaceId"),
                    requireStringOrNull(body, "functionCallId"),
                    requireStringOrNull(body, "path"),
                    requireString(body, "message"));
            default -> throw new A2uiValidationException("unknown body key: " + key);
        };
    }

    private List<Component> bindComponents(JsonNode array) {
        List<Component> out = new ArrayList<>();
        for (JsonNode item : array) {
            out.add(bindComponent(item));
        }
        return out;
    }

    private Component bindComponent(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new A2uiValidationException("component must be a JSON object");
        }
        String id = requireString(node, "id");
        String component = requireString(node, "component");
        String catalogId = requireStringOrNull(node, "@catalogId");
        JsonNode accessibility = node.get("@accessibility");
        JsonNode metadata = node.get("@metadata");
        Map<String, JsonNode> properties = new LinkedHashMap<>();
        node.fieldNames().forEachRemaining(name -> {
            if (!name.equals("id") && !name.equals("component") && !name.equals("@catalogId")
                    && !name.equals("@accessibility") && !name.equals("@metadata")) {
                properties.put(name, node.get(name));
            }
        });
        return new Component(id, component, catalogId, accessibility, metadata, properties);
    }

    private FunctionCall bindFunctionCall(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new A2uiValidationException("callFunction must be a JSON object");
        }
        return new FunctionCall(
                requireString(node, "@call"),
                requireStringOrNull(node, "catalogId"),
                node.get("args"));
    }

    private FunctionResponse bindFunctionResponse(JsonNode body) {
        if (!body.has("value") && !body.has("error")) {
            throw new A2uiValidationException("function response requires value or error");
        }
        return new FunctionResponse(
                requireString(body, "functionCallId"),
                body.get("value"),
                body.get("error"));
    }

    // --- 编码辅助 ---

    private ArrayNode componentsNode(List<Component> components) {
        ArrayNode array = mapper.createArrayNode();
        for (Component c : components) {
            ObjectNode node = mapper.createObjectNode();
            node.put("id", c.id());
            node.put("component", c.component());
            if (c.catalogId() != null) {
                node.put("@catalogId", c.catalogId());
            }
            if (c.accessibility() != null) {
                node.set("@accessibility", c.accessibility());
            }
            if (c.metadata() != null) {
                node.set("@metadata", c.metadata());
            }
            c.properties().forEach(node::set);
            array.add(node);
        }
        return array;
    }

    private ObjectNode functionCallNode(FunctionCall call) {
        ObjectNode node = mapper.createObjectNode();
        node.put("@call", call.name());
        if (call.catalogId() != null) {
            node.put("catalogId", call.catalogId());
        }
        if (call.args() != null) {
            node.set("args", call.args());
        }
        return node;
    }

    private ObjectNode functionResponseNode(FunctionResponse response) {
        ObjectNode node = mapper.createObjectNode();
        node.put("functionCallId", response.functionCallId());
        if (response.value() != null) {
            node.set("value", response.value());
        }
        if (response.error() != null) {
            node.set("error", response.error());
        }
        return node;
    }

    /** 拒绝 body 中的未知键（对应 schema 的 additionalProperties:false）。 */
    private void assertAllowedKeys(String bodyKey, JsonNode body) {
        Set<String> allowed = ALLOWED_BODY_KEYS.get(bodyKey);
        List<String> unknown = new ArrayList<>();
        body.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                unknown.add(name);
            }
        });
        if (!unknown.isEmpty()) {
            throw new A2uiValidationException(
                    "unknown field(s) " + unknown + " in body \"" + bodyKey + "\"");
        }
    }

    private JsonNode requireArray(JsonNode body, String field) {
        JsonNode v = body.get(field);
        if (v == null || !v.isArray()) {
            throw new A2uiValidationException("field \"" + field + "\" is required and must be an array");
        }
        return v;
    }

    private void putIfNotNull(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }
}
