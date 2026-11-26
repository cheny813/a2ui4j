package io.a2ui4j.core.message;

/** wire 键 "callAgentFunction"：请求 Agent 远程执行一个函数。 */
public record CallAgentFunction(
        String version,
        String surfaceId,
        String functionCallId,
        FunctionCall callFunction) implements RendererToAgentMessage {
}
