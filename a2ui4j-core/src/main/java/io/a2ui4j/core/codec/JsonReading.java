package io.a2ui4j.core.codec;

import io.a2ui4j.core.A2uiValidationException;

/** 严格绑定阶段共用的小型读取辅助。 */
final class JsonReading {

    private JsonReading() {
    }

    static String requireString(com.fasterxml.jackson.databind.JsonNode node, String field) {
        com.fasterxml.jackson.databind.JsonNode v = node.get(field);
        if (v == null || !v.isTextual()) {
            throw new A2uiValidationException("field \"" + field + "\" is required and must be a string");
        }
        return v.asText();
    }

    static String requireStringOrNull(com.fasterxml.jackson.databind.JsonNode node, String field) {
        com.fasterxml.jackson.databind.JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isTextual()) {
            throw new A2uiValidationException("field \"" + field + "\" must be a string");
        }
        return v.asText();
    }
}
