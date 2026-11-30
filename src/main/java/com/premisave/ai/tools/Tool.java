package com.premisave.ai.tools;

import com.premisave.ai.settings.SettingsService;

import tools.jackson.databind.JsonNode;

/** Something the agent can do. The model sees the name, description and schema, and asks for it by name with JSON input. */
public interface Tool {

    String name();

    String description();

    /** A JSON Schema object for the input. */
    JsonNode schema();

    /** What this call could do, from its input. It decides whether the person is asked first. */
    default Risk risk(JsonNode input) {
        return Risk.READ;
    }

    /** One line that tells the person what this call will do, shown on the approval card. */
    default String summary(JsonNode input) {
        return name();
    }

    /** Why the call is refused before it runs, or null. */
    default String refusal(JsonNode input) {
        return null;
    }

    /** False when an administrator switched this tool off. */
    default boolean enabled(SettingsService settings) {
        return true;
    }

    ToolResult run(ToolContext context, JsonNode input);
}
