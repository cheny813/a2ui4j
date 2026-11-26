package io.a2ui4j.core.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.a2ui4j.core.A2uiValidationException;
import io.a2ui4j.core.message.AgentToRendererMessage;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.message.CreateSurface;
import io.a2ui4j.core.message.UpdateComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * normalize 修复器测试：大模型原始操作输出的修复、白名单拦截与可观测性。
 * 已知缺陷模式（框架实战模式吸收）：丢 createSurface 前导、surfaceId 漂移、
 * 幻觉 catalog 外组件名、漏 version。
 */
class OperationParserTest {

    private static final String SURFACE_ID = "s1";
    private static final String CATALOG_ID = "acme:basic";
    private static final Set<String> WHITELIST = Set.of("Text", "Button", "Row");

    private final List<NormalizationFix> fixes = new ArrayList<>();

    private final NormalizationListener listener = fixes::add;

    private List<A2uiEnvelope> parse(String rawJson) {
        return OperationParser.parse(rawJson, SURFACE_ID, CATALOG_ID, WHITELIST, listener);
    }

    @Test
    void insertsCreateSurfacePreambleWhenMissing() {
        String raw = """
            [{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
              {"id":"t1","component":"Text","content":{"literal":"hi"}}]}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(2);
        CreateSurface preamble = (CreateSurface) out.get(0);
        assertThat(preamble.surfaceId()).isEqualTo("s1");
        assertThat(preamble.catalogId()).isEqualTo("acme:basic");
        assertThat(out.get(1)).isInstanceOf(UpdateComponents.class);
        assertThat(fixes).contains(new NormalizationFix(
                NormalizationFix.Type.INSERTED_CREATE_SURFACE, 0, "surfaceId=s1"));
    }

    @Test
    void rewritesDriftedSurfaceId() {
        String raw = """
            [{"version":"1.0","updateComponents":{"surfaceId":"model-hallucinated","components":[
              {"id":"t1","component":"Text","content":{"literal":"hi"}}]}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(2);
        UpdateComponents msg = (UpdateComponents) out.get(1);
        assertThat(msg.surfaceId()).isEqualTo("s1");
        assertThat(fixes).contains(new NormalizationFix(
                NormalizationFix.Type.REWROTE_SURFACE_ID, 0, "surfaceId \"model-hallucinated\" -> \"s1\""));
    }

    @Test
    void rewritesDriftedSurfaceIdOnAllMessages() {
        String raw = """
            [{"version":"1.0","updateComponents":{"surfaceId":"drift-a","components":[
              {"id":"t1","component":"Text","content":{"literal":"hi"}}]}},
             {"version":"1.0","deleteSurface":{"surfaceId":"drift-b"}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(3);
        assertThat(out.get(0)).isInstanceOf(CreateSurface.class);
        assertThat(((UpdateComponents) out.get(1)).surfaceId()).isEqualTo("s1");
        assertThat(((io.a2ui4j.core.message.DeleteSurface) out.get(2)).surfaceId()).isEqualTo("s1");
        assertThat(fixes).filteredOn(f -> f.type() == NormalizationFix.Type.REWROTE_SURFACE_ID).hasSize(2);
    }

    @Test
    void rewritesCreateSurfaceIdentityToTarget() {
        String raw = """
            [{"version":"1.0","createSurface":{"surfaceId":"drifted","catalogId":"other:catalog"}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        CreateSurface msg = (CreateSurface) out.get(0);
        assertThat(msg.surfaceId()).isEqualTo("s1");
        assertThat(msg.catalogId()).isEqualTo("acme:basic");
        assertThat(fixes).contains(new NormalizationFix(
                NormalizationFix.Type.REWROTE_SURFACE_ID, 0, "surfaceId \"drifted\" -> \"s1\""));
        assertThat(fixes).contains(new NormalizationFix(
                NormalizationFix.Type.REWROTE_CATALOG_ID, 0, "catalogId \"other:catalog\" -> \"acme:basic\""));
    }

    @Test
    void doesNotInsertPreambleWhenCreateSurfacePresent() {
        String raw = """
            [{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"acme:basic"}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(1);
        assertThat(fixes).noneMatch(f -> f.type() == NormalizationFix.Type.INSERTED_CREATE_SURFACE);
    }

    @Test
    void noFixReportedWhenIdentityAlreadyMatchesTarget() {
        String raw = """
            [{"version":"1.0","deleteSurface":{"surfaceId":"s1"}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(2);
        assertThat(fixes).filteredOn(f -> f.type() == NormalizationFix.Type.REWROTE_SURFACE_ID).isEmpty();
    }

    @Test
    void repairsMissingVersion() {
        String raw = """
            [{"deleteSurface":{"surfaceId":"s1"}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(2);
        assertThat(fixes).anyMatch(f -> f.type() == NormalizationFix.Type.REPAIRED_VERSION);
    }

    @Test
    void rejectsComponentOutsideCatalogWhitelist() {
        String raw = """
            [{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
              {"id":"m1","component":"MagicalCard","title":{"literal":"hi"}}]}}]
            """;
        assertThatThrownBy(() -> parse(raw))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("MagicalCard");
    }

    @Test
    void surfaceComponentAllowedEvenIfNotInWhitelist() {
        String raw = """
            [{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"acme:basic","components":[
              {"id":"root","component":"Surface","child":"t1"},
              {"id":"t1","component":"Text","content":{"literal":"hi"}}]}}]
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(1);
    }

    @Test
    void rejectsRendererToAgentBodyInOperationsOutput() {
        String raw = """
            [{"version":"1.0","action":{"name":"submit","surfaceId":"s1","sourceComponentId":"b1","timestamp":"t"}}]
            """;
        assertThatThrownBy(() -> parse(raw))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("agent-to-renderer");
    }

    @Test
    void supportsJsonlInput() {
        String raw = """
            {"version":"1.0","deleteSurface":{"surfaceId":"s1"}}
            {"version":"1.0","updateDataModel":{"surfaceId":"s1","path":"/a","value":1}}
            """;
        List<A2uiEnvelope> out = parse(raw);
        assertThat(out).hasSize(3);
    }

    @Test
    void listenerlessOverloadWorks() {
        String raw = """
            [{"version":"1.0","deleteSurface":{"surfaceId":"s1"}}]
            """;
        List<A2uiEnvelope> out = OperationParser.parse(raw, SURFACE_ID, CATALOG_ID, WHITELIST);
        assertThat(out).hasSize(2);
        assertThat(out.get(0)).isInstanceOf(AgentToRendererMessage.class);
    }

    @Test
    void nullWhitelistSkipsComponentCheck() {
        String raw = """
            [{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
              {"id":"m1","component":"Anything"}]}}]
            """;
        List<A2uiEnvelope> out = OperationParser.parse(raw, SURFACE_ID, CATALOG_ID, null, listener);
        assertThat(out).hasSize(2);
    }

    @Test
    void rejectsBlankPayloadAndBlankSurfaceId() {
        assertThatThrownBy(() -> parse("   "))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("empty");
        assertThatThrownBy(() -> OperationParser.parse("[]", "  ", CATALOG_ID, WHITELIST))
                .isInstanceOf(A2uiValidationException.class)
                .hasMessageContaining("surfaceId");
    }
}
