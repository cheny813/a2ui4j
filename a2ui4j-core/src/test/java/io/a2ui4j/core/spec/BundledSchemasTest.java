package io.a2ui4j.core.spec;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 捆绑的 v1.0 官方 canonical schema 必须能从 classpath 加载。
 * 这些文件是对官方 a2ui 规范仓库 schema 的逐字节拷贝（上游 commit 524e4ea7，2026-11-25），
 * 来源声明见同资源目录下的 PROVENANCE.md。
 */
class BundledSchemasTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode load(String path) throws Exception {
        try (InputStream in = BundledSchemasTest.class.getResourceAsStream(path)) {
            assertThat(in).as("classpath resource %s", path).isNotNull();
            return MAPPER.readTree(in);
        }
    }

    private static Set<String> fieldNames(JsonNode object) {
        Set<String> names = new HashSet<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    void agentToRendererSchemaBundledWithAllSixBodies() throws Exception {
        JsonNode schema = load("/spec/v1_0/json/agent_to_renderer.json");
        JsonNode defs = schema.get("$defs");
        assertThat(defs).isNotNull();
        // 六种 body 定义为 $defs 下的 "Message" 后缀条目；wire 键出现在根 oneOf 中。
        assertThat(fieldNames(defs)).contains("CreateSurfaceMessage", "UpdateComponentsMessage",
                "UpdateDataModelMessage", "DeleteSurfaceMessage", "CallRendererFunctionMessage",
                "AgentFunctionResponseMessage");
    }

    @Test
    void rendererToAgentSchemaBundledWithAllFourBodies() throws Exception {
        JsonNode schema = load("/spec/v1_0/json/renderer_to_agent.json");
        assertThat(schema.get("properties").get("version").get("const").asText()).isEqualTo("1.0");
        // 四种 body 内联在根 oneOf 中：恰 4 个分支，每个分支 required 为 [wireKey, version]。
        JsonNode oneOf = schema.get("oneOf");
        assertThat(oneOf.size()).isEqualTo(4);
        Set<String> wireKeys = new HashSet<>();
        for (JsonNode branch : oneOf) {
            JsonNode required = branch.get("required");
            assertThat(required.size()).isEqualTo(2);
            wireKeys.add(required.get(0).asText());
        }
        assertThat(wireKeys).containsExactlyInAnyOrder(
                "action", "callAgentFunction", "rendererFunctionResponse", "error");
    }

    @Test
    void commonTypesSchemaBundled() throws Exception {
        JsonNode schema = load("/spec/v1_0/json/common_types.json");
        assertThat(schema.get("$defs")).isNotNull();
        assertThat(fieldNames(schema.get("$defs"))).contains("ComponentCommon", "DynamicValue");
    }
}
