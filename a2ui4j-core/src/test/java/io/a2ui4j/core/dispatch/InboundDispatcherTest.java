package io.a2ui4j.core.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.Action;
import io.a2ui4j.core.message.CallAgentFunction;
import io.a2ui4j.core.message.ErrorMessage;
import io.a2ui4j.core.message.RendererFunctionResponseMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 前端回流入站消息（action / callAgentFunction / rendererFunctionResponse / error）
 * 的分发契约：按信封唯一的 body 键路由到 handler 对应方法；error 的两种形态
 * （校验失败形态带 path，通用形态 surfaceId XOR functionCallId）均解析出公共字段；
 * 信封多 key（违反 minProperties/maxProperties=2）与错误方向的消息被拒绝。
 */
class InboundDispatcherTest {

    private final InboundDispatcher dispatcher = new InboundDispatcher();

    /** 记录被调用的路由方法名，供断言。 */
    private static final class RecordingHandler implements RendererToAgentHandler {
        final List<String> routes = new ArrayList<>();
        Action action;
        CallAgentFunction callAgentFunction;
        RendererFunctionResponseMessage rendererFunctionResponse;
        ErrorMessage error;

        @Override
        public void onAction(Action message) {
            routes.add("onAction");
            this.action = message;
        }

        @Override
        public void onCallAgentFunction(CallAgentFunction message) {
            routes.add("onCallAgentFunction");
            this.callAgentFunction = message;
        }

        @Override
        public void onRendererFunctionResponse(RendererFunctionResponseMessage message) {
            routes.add("onRendererFunctionResponse");
            this.rendererFunctionResponse = message;
        }

        @Override
        public void onError(ErrorMessage message) {
            routes.add("onError");
            this.error = message;
        }
    }

    @Test
    void routesActionToOnAction() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","action":{"name":"submit_form","userMessage":"Send it",
             "surfaceId":"s1","sourceComponentId":"btn1","timestamp":"2026-01-01T00:00:00Z",
             "context":{"form":{"email":"a@b.c"}}}}
            """, handler);
        assertThat(handler.routes).containsExactly("onAction");
        assertThat(handler.action.name()).isEqualTo("submit_form");
        assertThat(handler.action.userMessage()).contains("Send it");
        assertThat(handler.action.surfaceId()).isEqualTo("s1");
        assertThat(handler.action.sourceComponentId()).isEqualTo("btn1");
        assertThat(handler.action.context().at("/form/email").asText()).isEqualTo("a@b.c");
    }

    @Test
    void routesCallAgentFunctionToOnCallAgentFunction() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","callAgentFunction":{"surfaceId":"s1","functionCallId":"fc1",
             "callFunction":{"@call":"searchFlights","args":{"from":"SFO","to":"TYO"}}}}
            """, handler);
        assertThat(handler.routes).containsExactly("onCallAgentFunction");
        assertThat(handler.callAgentFunction.functionCallId()).isEqualTo("fc1");
        assertThat(handler.callAgentFunction.callFunction().name()).isEqualTo("searchFlights");
        assertThat(handler.callAgentFunction.callFunction().args().at("/from").asText()).isEqualTo("SFO");
    }

    @Test
    void routesRendererFunctionResponseWithValue() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","rendererFunctionResponse":{"functionCallId":"fr1",
             "value":{"flights":["UA123"]}}}
            """, handler);
        assertThat(handler.routes).containsExactly("onRendererFunctionResponse");
        assertThat(handler.rendererFunctionResponse.response().functionCallId()).isEqualTo("fr1");
        assertThat(handler.rendererFunctionResponse.response().value().at("/flights/0").asText())
                .isEqualTo("UA123");
        assertThat(handler.rendererFunctionResponse.response().error()).isNull();
    }

    @Test
    void routesValidationErrorFormWithPathAndSurfaceId() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","error":{"code":"VALIDATION_FAILED","surfaceId":"s1",
             "path":"/components/0/text","message":"Text is required"}}
            """, handler);
        assertThat(handler.routes).containsExactly("onError");
        assertThat(handler.error.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(handler.error.path()).isEqualTo("/components/0/text");
        assertThat(handler.error.surfaceId()).isEqualTo("s1");
        assertThat(handler.error.functionCallId()).isNull();
    }

    @Test
    void routesGenericErrorFormWithSurfaceIdOnly() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","error":{"code":"RENDER_CRASH","surfaceId":"s1",
             "message":"surface failed to render"}}
            """, handler);
        assertThat(handler.routes).containsExactly("onError");
        assertThat(handler.error.code()).isEqualTo("RENDER_CRASH");
        assertThat(handler.error.surfaceId()).isEqualTo("s1");
        assertThat(handler.error.functionCallId()).isNull();
        assertThat(handler.error.path()).isNull();
    }

    @Test
    void routesGenericErrorFormWithFunctionCallIdOnly() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatch("""
            {"version":"1.0","error":{"code":"CALL_TIMEOUT","functionCallId":"fc1",
             "message":"function call timed out"}}
            """, handler);
        assertThat(handler.routes).containsExactly("onError");
        assertThat(handler.error.code()).isEqualTo("CALL_TIMEOUT");
        assertThat(handler.error.functionCallId()).isEqualTo("fc1");
        assertThat(handler.error.surfaceId()).isNull();
    }

    @Test
    void rejectsEnvelopeWithMoreThanOneBodyKey() {
        RecordingHandler handler = new RecordingHandler();
        // minProperties/maxProperties=2：version + 恰好一个 body key
        assertThatThrownBy(() -> dispatcher.dispatch("""
            {"version":"1.0","action":{"name":"a","surfaceId":"s1",
             "sourceComponentId":"c","timestamp":"t"},
             "error":{"code":"X","message":"m","surfaceId":"s1"}}
            """, handler))
                .isInstanceOf(A2uiValidationException.class);
        assertThat(handler.routes).isEmpty();
    }

    @Test
    void rejectsAgentToRendererDirectionMessage() {
        RecordingHandler handler = new RecordingHandler();
        assertThatThrownBy(() -> dispatcher.dispatch("""
            {"version":"1.0","createSurface":{"surfaceId":"s1"}}
            """, handler))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("renderer-to-agent");
        assertThat(handler.routes).isEmpty();
    }

    @Test
    void dispatchAllRoutesJsonlInOrder() {
        RecordingHandler handler = new RecordingHandler();
        dispatcher.dispatchAll("""
            {"version":"1.0","action":{"name":"a1","surfaceId":"s1","sourceComponentId":"c","timestamp":"t"}}
            {"version":"1.0","error":{"code":"E","surfaceId":"s1","message":"m"}}
            {"version":"1.0","rendererFunctionResponse":{"functionCallId":"fr1","value":42}}
            """, handler);
        assertThat(handler.routes).containsExactly(
                "onAction", "onError", "onRendererFunctionResponse");
        assertThat(handler.action.name()).isEqualTo("a1");
        assertThat(handler.error.code()).isEqualTo("E");
        assertThat(handler.rendererFunctionResponse.response().value().asInt()).isEqualTo(42);
    }
}
