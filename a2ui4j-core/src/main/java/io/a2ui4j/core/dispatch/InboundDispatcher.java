package io.a2ui4j.core.dispatch;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.codec.A2uiCodec;
import io.a2ui4j.core.message.Action;
import io.a2ui4j.core.message.AgentToRendererMessage;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.message.CallAgentFunction;
import io.a2ui4j.core.message.ErrorMessage;
import io.a2ui4j.core.message.RendererFunctionResponseMessage;
import io.a2ui4j.core.message.RendererToAgentMessage;
import java.util.List;

/**
 * 渲染端回流入站消息的分发器：解析（codec 绑定）后按信封唯一的 body 键路由到
 * {@link RendererToAgentHandler} 的对应回调。
 *
 * <p>结构约束（信封恰好两属性、body 未知键拒绝）由 {@link A2uiCodec} 的严格绑定承担；
 * error 两种形态的公共字段（code/path/surfaceId/functionCallId/message）由 codec 绑定到
 * {@link ErrorMessage}，形态级互斥（通用形态 surfaceId XOR functionCallId）与取值域等
 * 完整约束属 schema 校验器职责，本类不复制任何协议规则。分发只负责路由。
 */
public final class InboundDispatcher {

    private final A2uiCodec codec = new A2uiCodec();

    /** 解析单个信封 JSON 并分发。 */
    public void dispatch(String json, RendererToAgentHandler handler) {
        dispatch(codec.decode(json), handler);
    }

    /** 将已绑定的消息分发到 handler；Agent→Renderer 方向的消息被拒绝。 */
    public void dispatch(A2uiEnvelope message, RendererToAgentHandler handler) {
        if (!(message instanceof RendererToAgentMessage inbound)) {
            throw new A2uiValidationException(
                    "dispatcher expects a renderer-to-agent message, got: "
                            + message.getClass().getSimpleName());
        }
        if (inbound instanceof Action m) {
            handler.onAction(m);
        } else if (inbound instanceof CallAgentFunction m) {
            handler.onCallAgentFunction(m);
        } else if (inbound instanceof RendererFunctionResponseMessage m) {
            handler.onRendererFunctionResponse(m);
        } else if (inbound instanceof ErrorMessage m) {
            handler.onError(m);
        }
    }

    /** 解析 JSONL（每行一个信封）或 JSON 数组并按顺序逐条分发。 */
    public void dispatchAll(String jsonlOrArray, RendererToAgentHandler handler) {
        List<A2uiEnvelope> messages = codec.decodeAll(jsonlOrArray);
        for (A2uiEnvelope message : messages) {
            dispatch(message, handler);
        }
    }

    /** 将一批已绑定的消息按顺序逐条分发。 */
    public void dispatchAll(List<A2uiEnvelope> messages, RendererToAgentHandler handler) {
        for (A2uiEnvelope message : messages) {
            dispatch(message, handler);
        }
    }
}
