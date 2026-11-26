package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * wire 键 "action"：渲染端上报的用户发起动作。按 v1.0 规范，
 * name / surfaceId / sourceComponentId / timestamp / context 均为必填。
 */
public record Action(
        String version,
        String name,
        String userMessage,
        String surfaceId,
        String sourceComponentId,
        String timestamp,
        JsonNode context,
        JsonNode metadata) implements RendererToAgentMessage {
}
