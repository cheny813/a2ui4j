package io.a2ui4j.core.message;

/** 渲染端发给 Agent 的消息（四个 wire 键）。 */
public sealed interface RendererToAgentMessage extends A2uiEnvelope
        permits Action, CallAgentFunction, RendererFunctionResponseMessage, ErrorMessage {
}
