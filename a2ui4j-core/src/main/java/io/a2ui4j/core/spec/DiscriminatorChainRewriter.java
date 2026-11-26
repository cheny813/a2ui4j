package io.a2ui4j.core.spec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * 在 schema 的内存副本上，把由互斥 {@code @call const} 判别的宽 oneOf 改写为
 * if/then/else 链——只求值匹配分支，避免深层嵌套函数调用上的指数级展开。
 *
 * <p>catalog 的 anyFunction 等 oneOf 各分支是 {@code $ref} 指向的函数定义，
 * const 判别器藏在引用目标内；校验器为 unevaluatedProperties 收集注解时会跑完
 * 全部分支，嵌套 and/or/not 调用实测单条消息可达 25 分钟。改写解引用取得 const
 * 判别值，语义严格等价（互斥 const 决定唯一分支），但非匹配分支仅 O(1) 比较。
 *
 * <p>调用方须在外部引用已改写为文档内引用后、schema 编译前调用本方法；
 * 磁盘捆绑资产逐字节不动，改写只发生在传入的内存副本上。
 */
public final class DiscriminatorChainRewriter {

    private DiscriminatorChainRewriter() {
    }

    /** 就地改写整棵 schema 文档中符合条件的宽 oneOf。 */
    public static void rewrite(JsonNode document) {
        rewrite(document, document);
    }

    private static void rewrite(JsonNode node, JsonNode root) {
        if (node instanceof ObjectNode obj) {
            if (obj.get("oneOf") instanceof ArrayNode branches && branches.size() > 1) {
                List<String> names = new ArrayList<>();
                boolean allDiscriminated = true;
                for (JsonNode branch : branches) {
                    JsonNode target = branch.has("$ref")
                            ? resolveLocalRef(root, branch.get("$ref").asText()) : branch;
                    JsonNode discriminator = target == null ? null
                            : target.path("properties").path("@call").path("const");
                    if (discriminator == null || !discriminator.isTextual()) {
                        allDiscriminated = false;
                        break;
                    }
                    names.add(discriminator.asText());
                }
                if (allDiscriminated && names.size() == new HashSet<>(names).size()) {
                    ObjectNode chain = discriminatorChain(names, branches, 0);
                    obj.remove("oneOf");
                    chain.fields().forEachRemaining(entry -> obj.set(entry.getKey(), entry.getValue()));
                }
            }
            obj.fields().forEachRemaining(entry -> rewrite(entry.getValue(), root));
        } else if (node.isArray()) {
            node.forEach(child -> rewrite(child, root));
        }
    }

    private static ObjectNode discriminatorChain(List<String> names, ArrayNode branches, int index) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        ObjectNode ifClause = node.putObject("if");
        ifClause.putArray("required").add("@call");
        ifClause.putObject("properties").putObject("@call").put("const", names.get(index));
        node.set("then", branches.get(index).deepCopy());
        if (index + 1 < names.size()) {
            node.set("else", discriminatorChain(names, branches, index + 1));
        } else {
            node.put("else", false);
        }
        return node;
    }

    private static JsonNode resolveLocalRef(JsonNode root, String ref) {
        if (!ref.startsWith("#/")) {
            return null;
        }
        JsonNode current = root;
        for (String segment : ref.substring(2).split("/")) {
            current = current.get(segment.replace("~1", "/").replace("~0", "~"));
            if (current == null) {
                return null;
            }
        }
        return current;
    }
}
