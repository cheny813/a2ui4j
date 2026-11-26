package io.a2ui4j.core.message;

/** wire 键 "deleteSurface"。 */
public record DeleteSurface(
        String version,
        String surfaceId) implements AgentToRendererMessage {
}
