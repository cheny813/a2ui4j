package io.a2ui4j.catalog.spec;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * catalog 定义 schema 捆绑进 a2ui4j-catalog。它不是自包含的：内部引用了
 * common_types.json 的 #/$defs/Extensions，因此必须与其一同捆绑。
 * 这些文件是对官方 a2ui 规范仓库 schema 的逐字节拷贝（上游 commit 524e4ea7，
 * 2026-11-25），来源声明见同资源目录下的 PROVENANCE.md。
 */
class CatalogSchemaBundledTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode load(String path) throws Exception {
        try (InputStream in = CatalogSchemaBundledTest.class.getResourceAsStream(path)) {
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
    void catalogDefinitionSchemaBundled() throws Exception {
        JsonNode schema = load("/spec/v1_0/json/catalog_definition.json");
        JsonNode defs = schema.get("$defs");
        assertThat(defs).isNotNull();
        assertThat(fieldNames(defs)).contains("ComponentDefinition", "FunctionDefinition", "LeafDefinition");
    }

    @Test
    void catalogDefinitionRequiresAnyComponentAndAnyFunction() throws Exception {
        JsonNode schema = load("/spec/v1_0/json/catalog_definition.json");
        // catalog 文档内嵌自己的 "$defs" 对象（顶层 properties."$defs"）：必须含
        // anyComponent 与 anyFunction，二者是该内嵌对象的 required 键——这是协议统一校验入口。
        JsonNode embeddedDefs = schema.get("properties").get("$defs");
        assertThat(embeddedDefs.get("required").toString()).contains("anyComponent").contains("anyFunction");
        assertThat(schema.get("required").toString()).isEqualTo("[\"catalogId\"]");
    }

    @Test
    void commonTypesBundledForExternalRefs() throws Exception {
        // catalog_definition.json 通过外部 $ref 引用 common_types.json 的 $defs.Extensions
        JsonNode common = load("/spec/v1_0/json/common_types.json");
        assertThat(fieldNames(common.get("$defs"))).contains("Extensions");
    }
}
