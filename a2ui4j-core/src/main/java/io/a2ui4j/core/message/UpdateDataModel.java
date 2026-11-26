package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * wire 键 "updateDataModel"。path 省略（或为 "/"）表示整个数据模型；
 * 显式 JSON null 的 value 表示删除该路径上的条目。
 */
public record UpdateDataModel(
        String version,
        String surfaceId,
        String path,
        JsonNode value) implements AgentToRendererMessage {
}
