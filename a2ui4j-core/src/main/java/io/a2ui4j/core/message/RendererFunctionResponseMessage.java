package io.a2ui4j.core.message;

/** wire 键 "rendererFunctionResponse"：渲染端对 callRendererFunction 的应答。 */
public record RendererFunctionResponseMessage(
        String version,
        FunctionResponse response) implements RendererToAgentMessage {
}
