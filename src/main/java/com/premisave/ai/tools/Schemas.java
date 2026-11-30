package com.premisave.ai.tools;

import com.premisave.ai.util.Js;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/** Builds the JSON Schema of a tool's input without writing JSON by hand. */
final class Schemas {

    private final ObjectNode root = Js.object();
    private final ObjectNode props = root.putObject("properties");
    private final ArrayNode required = Js.array();

    private Schemas() {
        root.put("type", "object");
    }

    static Schemas object() {
        return new Schemas();
    }

    Schemas string(String name, String description, boolean isRequired) {
        ObjectNode p = props.putObject(name);
        p.put("type", "string");
        p.put("description", description);
        return mark(name, isRequired);
    }

    Schemas choice(String name, String description, List<String> values, boolean isRequired) {
        ObjectNode p = props.putObject(name);
        p.put("type", "string");
        p.put("description", description);
        ArrayNode e = p.putArray("enum");
        values.forEach(e::add);
        return mark(name, isRequired);
    }

    Schemas integer(String name, String description, boolean isRequired) {
        ObjectNode p = props.putObject(name);
        p.put("type", "integer");
        p.put("description", description);
        return mark(name, isRequired);
    }

    Schemas bool(String name, String description, boolean isRequired) {
        ObjectNode p = props.putObject(name);
        p.put("type", "boolean");
        p.put("description", description);
        return mark(name, isRequired);
    }

    /** A free form JSON object, for a request body or a set of query parameters. */
    Schemas map(String name, String description, boolean isRequired) {
        ObjectNode p = props.putObject(name);
        p.put("type", "object");
        p.put("description", description);
        p.put("additionalProperties", true);
        return mark(name, isRequired);
    }

    private Schemas mark(String name, boolean isRequired) {
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    JsonNode build() {
        if (required.size() > 0) {
            root.set("required", required);
        }
        return root;
    }
}
