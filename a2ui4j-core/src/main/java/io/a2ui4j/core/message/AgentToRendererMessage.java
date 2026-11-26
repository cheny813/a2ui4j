package io.a2ui4j.core.message;

/** Agent 发给渲染端的消息（六个 wire 键）。 */
public sealed interface AgentToRendererMessage extends A2uiEnvelope
        permits CreateSurface, UpdateComponents, UpdateDataModel, DeleteSurface,
        CallRendererFunction, AgentFunctionResponse {
}
