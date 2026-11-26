package io.a2ui4j.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * catalog 驱动的 system prompt 片段生成器。纯函数、零 LLM 调用：
 * 哨兵标签输出契约 + 组件签名合成（属性 required/类型来自 catalog schema）+
 * 可用函数清单 + catalog 作者使用说明（如有）。
 *
 * <p>{@code clientComponents} 是宿主声明的渲染端组件能力：客户端不支持的组件
 * 不进 prompt（模型不应生成渲染端无法呈现的 UI）。null/空集表示未声明，输出
 * catalog 全部组件。函数清单不受其影响（{@code @call} 形态由协议与 catalog
 * 决定，与客户端组件能力正交）。组件/函数定义中的 {@code component}/{@code @call}
 * const 判别器属协议管线，不进签名。
 */
public final class CatalogPromptBuilder {

    private CatalogPromptBuilder() {
    }

    /** 生成 system prompt 片段。宿主将其拼入自己的角色/工作流 prompt。 */
    public static String systemPrompt(CatalogApi catalog, Set<String> clientComponents) {
        Objects.requireNonNull(catalog, "catalog");

        List<String> sections = new ArrayList<>();
        sections.add(outputContract(catalog));
        sections.add(componentSection(catalog, clientComponents));
        sections.add(functionSection(catalog));
        if (catalog.instructions() != null && !catalog.instructions().isBlank()) {
            sections.add("## Catalog Instructions\n\n" + catalog.instructions());
        }
        return sections.stream()
                .filter(section -> !section.isEmpty())
                .collect(Collectors.joining("\n\n"));
    }

    private static String outputContract(CatalogApi catalog) {
        return """
                # A2UI Output Contract

                When you generate user interfaces, emit A2UI messages as JSON wrapped in a \
                single <a2ui-json>...</a2ui-json> block. Rules:
                - The block must contain complete, well-formed JSON: either a single message \
                object or an array of messages.
                - Every message carries "version": "1.0".
                - The first message must be a createSurface; every later message targets the \
                same surfaceId.
                - Use only the components and functions of catalog %s listed below.""".formatted(catalog.id());
    }

    private static String componentSection(CatalogApi catalog, Set<String> clientComponents) {
        List<String> signatures = new ArrayList<>();
        for (var entry : catalog.components().entrySet()) {
            if (clientComponents != null && !clientComponents.isEmpty()
                    && !clientComponents.contains(entry.getKey())) {
                continue;
            }
            signatures.add("- " + entry.getKey() + signature(entry.getValue(), "component"));
        }
        if (signatures.isEmpty()) {
            return "";
        }
        return "## Components\n\nRender only these components:\n"
                + String.join("\n", signatures);
    }

    private static String functionSection(CatalogApi catalog) {
        List<String> signatures = new ArrayList<>();
        for (var entry : catalog.functions().entrySet()) {
            JsonNode args = entry.getValue().path("properties").path("args");
            String returnType = entry.getValue().path("returnType").isTextual()
                    ? entry.getValue().path("returnType").asText()
                    : null;
            String sig = entry.getKey() + signature(args, "@call")
                    + (returnType != null ? " -> " + returnType : "");
            signatures.add("- " + sig);
        }
        if (signatures.isEmpty()) {
            return "";
        }
        return "## Functions\n\n"
                + "Callable functions (invoke as {\"@call\": \"<name>\", \"args\": {...}}):\n"
                + String.join("\n", signatures);
    }

    /**
     * 合成 "(prop*: Type, prop2: type(a|b))" 形态的签名。const 判别器属性（键名
     * discriminator）跳过；required 属性名带 *（取自定义的 required 数组）；类型
     * 标签解析见 typeLabel。
     */
    private static String signature(JsonNode def, String discriminator) {
        JsonNode properties = def == null ? null : def.get("properties");
        Set<String> required = requiredNames(def);
        List<String> parts = new ArrayList<>();
        if (properties != null && properties.isObject()) {
            properties.fields().forEachRemaining(entry -> {
                if (entry.getKey().equals(discriminator)) {
                    return;
                }
                parts.add(entry.getKey() + (required.contains(entry.getKey()) ? "*" : "")
                        + ": " + typeLabel(entry.getValue()));
            });
        }
        return "(" + String.join(", ", parts) + ")";
    }

    private static Set<String> requiredNames(JsonNode def) {
        JsonNode required = def == null ? null : def.get("required");
        if (required == null || !required.isArray()) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        required.forEach(name -> names.add(name.asText()));
        return names;
    }

    /**
     * 类型标签解析（保真于 schema 声明）：const 值 > type+enum 取值域 > 纯 enum >
     * $ref 目标尾段 > any。anyOf/oneOf 等复合结构如实显示 any（不猜形状）。
     */
    private static String typeLabel(JsonNode prop) {
        JsonNode constant = prop.get("const");
        if (constant != null && !constant.isNull()) {
            return "const(" + constant.asText() + ")";
        }
        String enumValues = enumValues(prop);
        JsonNode type = prop.get("type");
        if (type != null && !type.isNull()) {
            String base = type.isTextual()
                    ? type.asText()
                    : streamOf(type).collect(Collectors.joining("|"));
            return base + enumValues;
        }
        if (!enumValues.isEmpty()) {
            return "enum" + enumValues;
        }
        JsonNode ref = prop.get("$ref");
        if (ref != null && ref.isTextual()) {
            String target = ref.asText();
            int slash = target.lastIndexOf('/');
            return slash >= 0 ? target.substring(slash + 1) : target;
        }
        return "any";
    }

    private static String enumValues(JsonNode prop) {
        JsonNode enumNode = prop.get("enum");
        if (enumNode == null || !enumNode.isArray() || enumNode.isEmpty()) {
            return "";
        }
        return "(" + streamOf(enumNode).collect(Collectors.joining("|")) + ")";
    }

    private static java.util.stream.Stream<String> streamOf(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.isTextual() ? value.asText() : value.toString()));
        return values.stream();
    }
}
