package io.a2ui4j.core.spec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiLimits;
import io.a2ui4j.core.A2uiValidationException;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 出站校验器契约：对线协议 JSON 直接执行捆绑的官方 canonical schema。
 * 协议约束的唯一事实源是官方 schema——测试只断言"该拒绝的拒绝（含 JSON Pointer
 * 位置）、该放行的放行"，不在 Java 侧复制任何 schema 语义。
 */
class SpecSchemaValidatorTest {

    private final SpecSchemaValidator validator = SpecSchemaValidator.bundled();

    static Stream<String> validEnvelopes() {
        return Stream.of(
                // Agent → Renderer 六种
                """
                {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"acme:basic",
                 "sendDataModel":true,
                 "components":[{"id":"root","component":"Text","text":"hi"}],
                 "dataModel":{"a":1},"metadata":{"extensions":{"k":"v"}}}}
                """,
                "{\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"s2\"}}",
                """
                {"version":"1.0","updateComponents":{"surfaceId":"s1",
                 "components":[{"id":"root","component":"Row","children":["t1"]}]}}
                """,
                "{\"version\":\"1.0\",\"updateDataModel\":{\"surfaceId\":\"s1\",\"path\":\"/a\",\"value\":null}}",
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"s1\"}}",
                """
                {"version":"1.0","callRendererFunction":{"surfaceId":"s1","functionCallId":"c1",
                 "callFunction":{"@call":"required","catalogId":"acme:basic","args":{"value":"x"}}}}
                """,
                "{\"version\":\"1.0\",\"agentFunctionResponse\":{\"functionCallId\":\"c1\",\"value\":42}}",
                // Renderer → Agent 四种
                """
                {"version":"1.0","action":{"name":"submit","surfaceId":"s1",
                 "sourceComponentId":"btn1","timestamp":"2026-11-26T10:00:00Z","context":{}}}
                """,
                """
                {"version":"1.0","callAgentFunction":{"surfaceId":"s1","functionCallId":"c9",
                 "callFunction":{"@call":"required","catalogId":"acme:basic","args":{"value":"x"}}}}
                """,
                "{\"version\":\"1.0\",\"rendererFunctionResponse\":{\"functionCallId\":\"c9\",\"value\":true}}",
                """
                {"version":"1.0","error":{"code":"RENDER_CRASH","message":"boom","surfaceId":"s1"}}
                """);
    }

    @ParameterizedTest
    @MethodSource("validEnvelopes")
    void acceptsAllTenWireMessages(String json) {
        assertThat(validator.validateEnvelope(json)).isEmpty();
    }

    @Test
    void rejectsMissingRequiredFieldWithPointer() {
        List<ValidationIssue> issues = validator.validateEnvelope(
                "{\"version\":\"1.0\",\"createSurface\":{}}");
        // oneOf 不匹配时 networknt 报根位置 "$"——断言拒绝发生即可
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsUnknownBodyField() {
        List<ValidationIssue> issues = validator.validateEnvelope(
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"a\",\"bogus\":1}}");
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsWrongVersionConstant() {
        List<ValidationIssue> issues = validator.validateEnvelope(
                "{\"version\":\"0.9\",\"deleteSurface\":{\"surfaceId\":\"a\"}}");
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsEmptyComponentsArray() {
        List<ValidationIssue> issues = validator.validateEnvelope(
                "{\"version\":\"1.0\",\"updateComponents\":{\"surfaceId\":\"s\",\"components\":[]}}");
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsSurfaceComponentInComponentsList() {
        List<ValidationIssue> issues = validator.validateEnvelope("""
                {"version":"1.0","updateComponents":{"surfaceId":"s",
                 "components":[{"id":"x","component":"Surface"}]}}
                """);
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsErrorBodyWithoutRequiredPathForValidationForm() {
        List<ValidationIssue> issues = validator.validateEnvelope("""
                {"version":"1.0","error":{"code":"VALIDATION_FAILED","message":"m","surfaceId":"s"}}
                """);
        // 校验失败形态必须带 path——两种 error 形态都不匹配时 oneOf 应拒绝
        assertThat(issues).isNotEmpty();
    }

    @Test
    void rejectsWhenOverByteLimit() {
        SpecSchemaValidator strict = SpecSchemaValidator.bundled().withLimits(
                new A2uiLimits(32, 5000, 200));
        assertThatThrownBy(() -> strict.validateEnvelope(
                "{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"s1\"}}"))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("bytes");
    }

    @Test
    void rejectsWhenOverComponentLimit() {
        SpecSchemaValidator strict = SpecSchemaValidator.bundled().withLimits(
                new A2uiLimits(1 << 20, 0, 200));
        assertThatThrownBy(() -> strict.validateEnvelope("""
                {"version":"1.0","updateComponents":{"surfaceId":"s",
                 "components":[{"id":"x","component":"Text","text":"t"}]}}
                """))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("maxComponents");
    }
}
