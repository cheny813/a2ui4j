package io.a2ui4j.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * 官方 CatalogApi 契约（web_core/src/catalog/types.ts）的 Java 投影，按本库
 * "仅校验不执行"红线裁剪：invoker / componentRefMap / validationSchema 等
 * 执行期成员不纳入。组件与函数定义的强类型视图留待 prompt / schema 生成
 * 真实消费其结构时再引入，当前以 JsonNode 保真持有。
 */
public interface CatalogApi {

    /** catalog 唯一标识（文档 catalogId）。 */
    String id();

    /** catalog 声明的协议版本；文档缺省时按官方 schema 语义回落 "0.9"。 */
    String protocolVersion();

    /** 完整 catalog 文档（prompt 生成用）。返回深拷贝，调用方可安全修改。 */
    JsonNode toJson();

    /** 组件定义映射（键=组件名）。不可变；catalog 外组件名查询返回 null（absent）。 */
    Map<String, JsonNode> components();

    /** 函数定义映射（键=函数名）。不可变。 */
    Map<String, JsonNode> functions();

    /** catalog 使用说明（markdown）；文档未提供时为 null。 */
    String instructions();

    /**
     * 组件名白名单全集。协议保留组件 {@code Surface} 不在其中——它不出现在任何
     * catalog 的组件映射里，但 createSurface 内联组件中合法存在，调用方按协议恒放行。
     */
    Set<String> knownComponents();
}
