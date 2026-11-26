package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/**
 * 线协议上的 UI 组件：公共外壳（id / component 以及 "@catalogId"、"@accessibility"、
 * "@metadata" 三个 @ 属性）加上其余 catalog 定义的属性。属性值在本层保留为原始 JSON；
 * 结合 catalog 对属性做类型化（动态值、子列表等）属于 catalog/校验层的职责。
 */
public record Component(
        String id,
        String component,
        String catalogId,
        JsonNode accessibility,
        JsonNode metadata,
        Map<String, JsonNode> properties) {
}
