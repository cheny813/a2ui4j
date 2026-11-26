# Schema 来源声明

本目录下的 JSON Schema 文件是官方 A2UI v1.0 canonical schema 的逐字节拷贝，
取自 google/a2ui 规范仓库，对应上游 commit
`524e4ea7acf9dd0ddb1a0ba1b4d389c6e0b1f96e`（2026-11-25）。

`catalog_definition.json` 不是自包含 schema：它通过外部 `$ref` 引用
`common_types.json` 的 `$defs/Extensions`，因此两者必须一同捆绑分发。

上游许可：Apache License 2.0，版权归 Google LLC 所有，详见仓库根目录的
THIRD-PARTY-NOTICES。

请勿就地修改这些文件；同步上游新版本时应整体替换。
