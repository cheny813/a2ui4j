package io.a2ui4j.core.message;

/** wire 键 "agentFunctionResponse"：Agent 对 callAgentFunction 的应答。 */
public record AgentFunctionResponse(
        String version,
        FunctionResponse response) implements AgentToRendererMessage {
}
