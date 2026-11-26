package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * agentFunctionResponse / rendererFunctionResponse 共用的应答形状：
 * functionCallId 加上 value 与 error 两者恰取其一（由 schema 的 oneOf 约束）。
 */
public record FunctionResponse(
        String functionCallId,
        JsonNode value,
        JsonNode error) {
}
