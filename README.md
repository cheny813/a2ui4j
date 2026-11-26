# a2ui4j

面向 Java 的 [A2UI](https://a2ui.org/) v1.0 协议库（Agent 侧 SDK）：加载 catalog、生成 system prompt、解析大模型输出、按官方 JSON Schema 校验 wire 消息，并把渲染端回流的消息分发给宿主。

**红线**：本库只做协议结构校验与消息编排，**不执行** `@call` / `@checks` 表达式，也不调用任何大模型。协议事实的唯一来源是捆绑的官方 schema 与 catalog 资产——磁盘资产逐字节保留，所有内联/引用改写只发生在内存副本中，零网络路径。

## 模块与坐标

| 模块 | Maven 坐标 | 职责 |
|---|---|---|
| `a2ui4j-core` | `io.a2ui4j:a2ui4j-core` | 10 种 wire 消息模型、JSONL 编解码、官方 schema 校验器、推理格式解析、normalize 修复、入站消息分发 |
| `a2ui4j-catalog` | `io.a2ui4j:a2ui4j-catalog` | catalog 加载与白名单、catalog 驱动 prompt 生成、catalog → JSON Schema 转换 |

当前版本 `1.0.0-SNAPSHOT`（对齐所实现的 A2UI 协议规范 v1.0），Java 17 基线。

```xml
<dependency>
  <groupId>io.a2ui4j</groupId>
  <artifactId>a2ui4j-catalog</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</dependency>
```

`a2ui4j-catalog` 传递依赖 `a2ui4j-core`；只用消息编解码与校验的项目可直接依赖 core。

## 快速开始

```java
import io.a2ui4j.catalog.*;
import io.a2ui4j.core.codec.A2uiCodec;
import io.a2ui4j.core.dispatch.*;
import io.a2ui4j.core.format.*;
import io.a2ui4j.core.message.A2uiEnvelope;
import io.a2ui4j.core.spec.SpecSchemaValidator;
import io.a2ui4j.core.spec.ValidationIssue;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;

// 1. 加载官方 basic catalog（也可加载宿主自定义 catalog.json）
try (var in = MyClass.class.getResourceAsStream("/spec/v1_0/catalogs/basic/catalog.json")) {
    CatalogApi catalog = JsonCatalog.load(new ObjectMapper().readTree(in));

    // 2. 生成 system prompt：只暴露渲染端声明支持的组件
    String prompt = CatalogPromptBuilder.systemPrompt(catalog, Set.of("Text", "Card"));

    // 3. 解析大模型响应：散文 + <a2ui-json> 块 → 文本段 + wire 消息
    List<ResponsePart> parts = new DirectJsonParser().parseResponse(llmOutput);
    List<A2uiEnvelope> messages = ((A2uiPart) parts.get(1)).a2ui();

    // 4. schema 校验（或先经 OperationParser 修复漏前导 / surfaceId 漂移）
    SpecSchemaValidator validator = SpecSchemaValidator.bundled();
    A2uiCodec codec = new A2uiCodec();
    for (A2uiEnvelope message : messages) {
        List<ValidationIssue> issues = validator.validateEnvelope(codec.encode(message));
        if (!issues.isEmpty()) { /* 拒绝并上报 */ }
    }

    // 5. 渲染端回流消息分发
    new InboundDispatcher().dispatch(inboundJson, new RendererToAgentHandler() { /* 四个回调 */ });
}
```

需要把结构化输出约束交给模型 API 时，用 `CatalogToJsonSchema.generate(catalog)` 得到自包含的数组契约 schema；白名单外的组件与函数无法通过它。

## 测试

```bash
mvn clean test
```

- 各模块的单元测试覆盖消息模型、编解码、schema 校验、normalize、推理格式、catalog 装配与消息分发。
- `a2ui4j-core` 内含官方 v1.0 conformance 用例的逐字节副本与重放测试（来源见测试资源目录的 `PROVENANCE.md`）。
- `a2ui4j-catalog` 的 `GoldenPathEndToEndTest` 走通「catalog 加载 → prompt → 解析 → 校验 → 分发」全链路。

结构化 schema 装配时，对由互斥 `@call` const 判别的宽 oneOf（如 catalog 的函数分派）会前置改写为 if/then/else 链——只求值匹配分支，避免深层嵌套函数调用上的指数级展开。官方 conformance 全量用例在常规测试运行中重放。

## 资产与许可

捆绑的官方 v1.0 schema、basic catalog 与测试资产来自 A2UI 上游仓库，版权归 Google LLC，按 Apache License 2.0 授权；来源提交记录在各资源目录的 `PROVENANCE.md` 中。本库自身同样采用 Apache License 2.0，详见 `LICENSE`。
