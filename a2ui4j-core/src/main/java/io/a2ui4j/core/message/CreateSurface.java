package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/**
 * wire 键 "createSurface"。组件树与初始数据模型可随本消息内联下发，也可省略、
 * 之后对同一 surfaceId 用 updateComponents / updateDataModel 逐块补发。
 */
public record CreateSurface(
        String version,
        String surfaceId,
        String catalogId,
        Boolean sendDataModel,
        List<Component> components,
        JsonNode dataModel,
        JsonNode metadata) implements AgentToRendererMessage {
}
