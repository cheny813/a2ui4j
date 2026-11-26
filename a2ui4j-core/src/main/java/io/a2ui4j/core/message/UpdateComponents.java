package io.a2ui4j.core.message;

import java.util.List;

/** wire 键 "updateComponents"：整体替换某个已存在 surface 的组件树。 */
public record UpdateComponents(
        String version,
        String surfaceId,
        List<Component> components) implements AgentToRendererMessage {
}
