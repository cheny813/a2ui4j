package io.a2ui4j.core.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.*;
import org.junit.jupiter.api.Test;

/**
 * 十种 wire 消息（v1.0）的编解码契约：
 * decode 把信封唯一的 body 键绑定到对应 sealed 类型；
 * encode 输出确定性（version 在前，随后 body 键，再按 schema 字段序）；
 * decodeAll 同时接受 JSONL 与 JSON 数组。
 */
class A2uiCodecTest {

    private final A2uiCodec codec = new A2uiCodec();

    // --- Agent → Renderer ---

    @Test
    void decodesCreateSurfaceWithInlineTree() {
        var msg = (CreateSurface) codec.decode("""
            {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"acme:basic",
             "sendDataModel":true,
             "components":[{"id":"root","component":"Text","text":"hello"}],
             "dataModel":{"flight":{"number":"UA123"}},
             "metadata":{"extensions":{"vendor_key":"v"}}}}
            """);
        assertThat(msg.version()).isEqualTo("1.0");
        assertThat(msg.surfaceId()).isEqualTo("s1");
        assertThat(msg.catalogId()).contains("acme:basic");
        assertThat(msg.sendDataModel()).isTrue();
        assertThat(msg.components()).hasSize(1);
        assertThat(msg.components().get(0).id()).isEqualTo("root");
        assertThat(msg.components().get(0).properties().get("text").asText()).isEqualTo("hello");
        assertThat(msg.dataModel().at("/flight/number").asText()).isEqualTo("UA123");
    }

    @Test
    void decodesCreateSurfaceWithoutOptionalFields() {
        var msg = (CreateSurface) codec.decode(
                "{\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"s2\"}}");
        assertThat(msg.components()).isNull();
        assertThat(msg.sendDataModel()).isNull();
    }

    @Test
    void decodesUpdateComponents() {
        var msg = (UpdateComponents) codec.decode("""
            {"version":"1.0","updateComponents":{"surfaceId":"s1",
             "components":[{"id":"root","component":"Row","children":["t1"]},
                           {"id":"t1","component":"Text","text":"x"}]}}
            """);
        assertThat(msg.components()).hasSize(2);
    }

    @Test
    void decodesUpdateDataModelIncludingNullDeleteValue() {
        var msg = (UpdateDataModel) codec.decode(
                "{\"version\":\"1.0\",\"updateDataModel\":{\"surfaceId\":\"s1\",\"path\":\"/a/b\",\"value\":null}}");
        assertThat(msg.path()).isEqualTo("/a/b");
        assertThat(msg.value().isNull()).isTrue();
        var root = (UpdateDataModel) codec.decode(
                "{\"version\":\"1.0\",\"updateDataModel\":{\"surfaceId\":\"s1\",\"value\":{}}}");
        assertThat(root.path()).isNull(); // path 省略表示整个数据模型
    }

    @Test
    void decodesDeleteSurfaceAndCallRendererFunction() {
        var del = (DeleteSurface) codec.decode(
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"s1\"}}");
        assertThat(del.surfaceId()).isEqualTo("s1");

        var call = (CallRendererFunction) codec.decode("""
            {"version":"1.0","callRendererFunction":{"surfaceId":"s1","functionCallId":"c1",
             "callFunction":{"@call":"validate","catalogId":"acme:basic","args":{"value":"x"}}}}
            """);
        assertThat(call.functionCallId()).isEqualTo("c1");
        assertThat(call.callFunction().name()).isEqualTo("validate");
        assertThat(call.callFunction().catalogId()).isEqualTo("acme:basic");
    }

    @Test
    void decodesAgentFunctionResponseWithValueOrError() {
        var ok = (AgentFunctionResponse) codec.decode("""
            {"version":"1.0","agentFunctionResponse":{"functionCallId":"c1","value":42}}
            """);
        assertThat(ok.response().functionCallId()).isEqualTo("c1");
        assertThat(ok.response().value().asInt()).isEqualTo(42);

        var err = (AgentFunctionResponse) codec.decode("""
            {"version":"1.0","agentFunctionResponse":{"functionCallId":"c2",
             "error":{"code":"NOT_FOUND","message":"nope"}}}
            """);
        assertThat(err.response().error().get("code").asText()).isEqualTo("NOT_FOUND");
    }

    // --- Renderer → Agent ---

    @Test
    void decodesAction() {
        var msg = (Action) codec.decode("""
            {"version":"1.0","action":{"name":"submit_flight","surfaceId":"s1",
             "sourceComponentId":"btn1","timestamp":"2026-11-26T10:00:00Z",
             "context":{"flight":"UA123"}}}
            """);
        assertThat(msg.name()).isEqualTo("submit_flight");
        assertThat(msg.sourceComponentId()).isEqualTo("btn1");
        assertThat(msg.context().get("flight").asText()).isEqualTo("UA123");
    }

    @Test
    void decodesCallAgentFunction() {
        var msg = (CallAgentFunction) codec.decode("""
            {"version":"1.0","callAgentFunction":{"surfaceId":"s1","functionCallId":"c9",
             "callFunction":{"@call":"search","catalogId":"acme:basic"}}}
            """);
        assertThat(msg.callFunction().name()).isEqualTo("search");
    }

    @Test
    void decodesRendererFunctionResponse() {
        var msg = (RendererFunctionResponseMessage) codec.decode(
                "{\"version\":\"1.0\",\"rendererFunctionResponse\":{\"functionCallId\":\"c9\",\"value\":true}}");
        assertThat(msg.response().functionCallId()).isEqualTo("c9");
    }

    @Test
    void decodesErrorInBothForms() {
        var validation = (ErrorMessage) codec.decode("""
            {"version":"1.0","error":{"code":"VALIDATION_FAILED","surfaceId":"s1",
             "path":"/components/0/text","message":"text missing"}}
            """);
        assertThat(validation.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(validation.path()).isEqualTo("/components/0/text");

        var generic = (ErrorMessage) codec.decode("""
            {"version":"1.0","error":{"code":"RENDER_CRASH","message":"boom","surfaceId":"s1"}}
            """);
        assertThat(generic.code()).isEqualTo("RENDER_CRASH");
        assertThat(generic.functionCallId()).isNull();

        var rpc = (ErrorMessage) codec.decode(
                "{\"version\":\"1.0\",\"error\":{\"code\":\"EXECUTION_ERROR\",\"message\":\"boom\",\"functionCallId\":\"c1\"}}");
        assertThat(rpc.functionCallId()).isEqualTo("c1");
        assertThat(rpc.surfaceId()).isNull();
    }

    // --- 信封规则 ---

    @Test
    void rejectsEnvelopesWithoutExactlyOneBodyKey() {
        assertThatThrownBy(() -> codec.decode("{\"version\":\"1.0\"}"))
                .isInstanceOf(A2uiValidationException.class);
        assertThatThrownBy(() -> codec.decode(
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"a\"},\"action\":{}}"))
                .isInstanceOf(A2uiValidationException.class);
        assertThatThrownBy(() -> codec.decode(
                "{\"version\":\"1.0\",\"noSuchBody\":{}}"))
                .isInstanceOf(A2uiValidationException.class);
    }

    @Test
    void rejectsWrongOrMissingVersion() {
        assertThatThrownBy(() -> codec.decode(
                "{\"version\":\"0.9\",\"deleteSurface\":{\"surfaceId\":\"a\"}}"))
                .isInstanceOf(A2uiValidationException.class);
        assertThatThrownBy(() -> codec.decode(
                "{\"deleteSurface\":{\"surfaceId\":\"a\"}}"))
                .isInstanceOf(A2uiValidationException.class);
    }

    @Test
    void rejectsUnknownOrMissingBodyFields() {
        assertThatThrownBy(() -> codec.decode(
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"a\",\"bogus\":1}}"))
                .isInstanceOf(A2uiValidationException.class);
        assertThatThrownBy(() -> codec.decode(
                "{\"version\":\"1.0\",\"deleteSurface\":{}}"))
                .isInstanceOf(A2uiValidationException.class);
    }

    // --- encode / 往返 ---

    @Test
    void encodeIsDeterministicAndRoundTrips() {
        String json = """
            {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"acme:basic",
             "sendDataModel":true,
             "components":[{"id":"root","component":"Text","text":"hi"}],
             "dataModel":{"a":1}}}
            """;
        var decoded = (CreateSurface) codec.decode(json);
        String encoded = codec.encode(decoded);
        // 字段序：version 在最前，body 字段按 schema 序（surfaceId, catalogId, sendDataModel, components, dataModel）
        assertThat(encoded).startsWith("{\"version\":\"1.0\",\"createSurface\":{");
        assertThat(encoded.indexOf("\"surfaceId\"")).isLessThan(encoded.indexOf("\"catalogId\""));
        assertThat(encoded.indexOf("\"catalogId\"")).isLessThan(encoded.indexOf("\"sendDataModel\""));
        assertThat(encoded.indexOf("\"sendDataModel\"")).isLessThan(encoded.indexOf("\"components\""));

        var reparsed = (CreateSurface) codec.decode(encoded);
        assertThat(reparsed).isEqualTo(decoded);
        assertThat(codec.encode(reparsed)).isEqualTo(encoded);
    }

    @Test
    void encodeRendererToAgentRoundTrips() {
        var action = (Action) codec.decode("""
            {"version":"1.0","action":{"name":"n","surfaceId":"s","sourceComponentId":"c",
             "timestamp":"2026-11-26T10:00:00Z","context":{}}}
            """);
        var reparsed = (Action) codec.decode(codec.encode(action));
        assertThat(reparsed).isEqualTo(action);
    }

    // --- decodeAll：JSONL 与 JSON 数组 ---

    @Test
    void decodeAllAcceptsJsonlAndArray() {
        String jsonl = """
            {"version":"1.0","deleteSurface":{"surfaceId":"a"}}
            {"version":"1.0","deleteSurface":{"surfaceId":"b"}}
            """;
        assertThat(codec.decodeAll(jsonl)).hasSize(2);

        String array = """
            [{"version":"1.0","deleteSurface":{"surfaceId":"a"}},
             {"version":"1.0","deleteSurface":{"surfaceId":"b"}}]
            """;
        assertThat(codec.decodeAll(array)).hasSize(2);
    }

    @Test
    void decodeAllRejectsGarbageLines() {
        assertThatThrownBy(() -> codec.decodeAll("not json\n"))
                .isInstanceOf(A2uiValidationException.class);
    }
}
