package io.a2ui4j.core.message;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 一次函数调用："@call" 为函数名，"catalogId" 覆盖 surface 级默认值，"args" 为
 * catalog 定义的参数对象。args 的具体形状由 catalog 校验，编解码层不做约束
 * （协议事实的唯一来源是官方 schema 与 catalog）。
 */
public record FunctionCall(
        String name,
        String catalogId,
        JsonNode args) {
}
