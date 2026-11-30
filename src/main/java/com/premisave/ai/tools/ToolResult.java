package com.premisave.ai.tools;

import com.premisave.ai.util.Js;

import java.util.Map;

/** What a tool hands back to the model: text, and whether it was a failure. */
public record ToolResult(String content, boolean error) {

    public static ToolResult ok(String text) {
        return new ToolResult(text, false);
    }

    public static ToolResult json(Object value) {
        return new ToolResult(Js.write(value), false);
    }

    public static ToolResult fail(String message) {
        return new ToolResult(Js.write(Map.of("error", message)), true);
    }
}
