package com.premisave.ai.util;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The only place that talks to the JSON library, so the rest of the service works with plain nodes and small helpers.
 * Reading never throws a library exception: bad text gives an IllegalArgumentException from {@link #parse}, or null from
 * {@link #parseOrNull}.
 */
public final class Js {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Js() {
    }

    public static JsonNode parse(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Not valid JSON: " + e.getMessage(), e);
        }
    }

    public static JsonNode parseOrNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Could not write JSON: " + e.getMessage(), e);
        }
    }

    public static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    public static ArrayNode array() {
        return MAPPER.createArrayNode();
    }

    /** A node for a map, list or plain value. */
    public static JsonNode tree(Object value) {
        return MAPPER.valueToTree(value);
    }

    /** The text of a node, or an empty string for a missing or null node. */
    public static String str(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        return node.asString();
    }

    public static String str(JsonNode node, String field) {
        return node == null ? "" : str(node.path(field));
    }

    public static int integer(JsonNode node, String field, int fallback) {
        JsonNode v = node == null ? null : node.path(field);
        if (v == null || !v.isNumber()) {
            return fallback;
        }
        return v.asInt(fallback);
    }

    public static boolean bool(JsonNode node, String field, boolean fallback) {
        JsonNode v = node == null ? null : node.path(field);
        if (v == null || v.isMissingNode() || v.isNull()) {
            return fallback;
        }
        if (v.isString()) {
            return "true".equalsIgnoreCase(v.asString());
        }
        return v.asBoolean(fallback);
    }

    public static boolean isObject(JsonNode node) {
        return node != null && node.isObject();
    }
}
