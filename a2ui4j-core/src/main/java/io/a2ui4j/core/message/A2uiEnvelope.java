package io.a2ui4j.core.message;

/**
 * A2UI v1.0 十种线协议消息的公共信封。顶层除 {@code version} 外恰好允许一个 body 键；
 * sealed 层次承载方向语义（Agent→Renderer 与 Renderer→Agent），新增消息类型时
 * switch 的穷尽性检查由编译器兜底。
 */
public sealed interface A2uiEnvelope permits AgentToRendererMessage, RendererToAgentMessage {

    /** 协议版本；v1.0 规范在两个方向上都将其固定为常量 "1.0"。 */
    String version();
}
