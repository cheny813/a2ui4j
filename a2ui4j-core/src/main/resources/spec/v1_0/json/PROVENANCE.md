# Schema 来源声明

本目录下的 JSON Schema 文件是官方 A2UI v1.0 canonical schema 的逐字节拷贝，
取自 google/a2ui 规范仓库，对应上游 commit
`524e4ea7acf9dd0ddb1a0ba1b4d389c6e0b1f96e`（2026-11-25）。

上游许可：Apache License 2.0，版权归 Google LLC 所有，详见仓库根目录的
THIRD-PARTY-NOTICES。

请勿就地修改这些文件；同步上游新版本时应整体替换。

## basic catalog

catalogs/basic/catalog.json 为官方 v1 basic catalog（同上游 commit）的逐字节拷贝。协议 schema 通过相对引用 catalog.json（解析为 specification/v1_0/catalog.json）指向它，本库按该解析 URI 注册，对应官方 SDK 的默认映射。
