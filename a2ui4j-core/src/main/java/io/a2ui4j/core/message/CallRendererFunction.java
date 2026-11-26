package io.a2ui4j.core.message;

/** wire 键 "callRendererFunction"：请求渲染端在本地执行一个函数。 */
public record CallRendererFunction(
        String version,
        String surfaceId,
        String functionCallId,
        FunctionCall callFunction) implements AgentToRendererMessage {
}
