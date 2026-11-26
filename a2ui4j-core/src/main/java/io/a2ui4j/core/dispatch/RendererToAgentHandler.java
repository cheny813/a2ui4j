package io.a2ui4j.core.dispatch;

import io.a2ui4j.core.message.Action;
import io.a2ui4j.core.message.CallAgentFunction;
import io.a2ui4j.core.message.ErrorMessage;
import io.a2ui4j.core.message.RendererFunctionResponseMessage;

/**
 * 渲染端回流入站消息的接收方契约。四种 Renderer→Agent 消息各对应一个回调，
 * {@link InboundDispatcher} 保证每条消息恰好触发其中一个方法。
 */
public interface RendererToAgentHandler {

    /** 用户在组件上发起的动作（wire 键 "action"）。 */
    void onAction(Action message);

    /** 渲染端请求调用 Agent 侧函数（wire 键 "callAgentFunction"）。 */
    void onCallAgentFunction(CallAgentFunction message);

    /** 渲染端函数执行完毕的应答（wire 键 "rendererFunctionResponse"）。 */
    void onRendererFunctionResponse(RendererFunctionResponseMessage message);

    /** 渲染端报告错误（wire 键 "error"，覆盖校验失败与通用两种形态）。 */
    void onError(ErrorMessage message);
}
