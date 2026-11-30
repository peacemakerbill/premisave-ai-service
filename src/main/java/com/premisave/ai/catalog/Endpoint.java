package com.premisave.ai.catalog;

import java.util.List;

/** One endpoint of one service, as the scanner read it from the controllers. */
public record Endpoint(String service, String method, String path, String summary, String access, List<String> pathVariables,
                       List<Param> query, String bodyType, List<Field> bodyFields, boolean multipart, String controller) {

    public record Param(String name, String type, boolean required, String defaultValue) {
    }

    public record Field(String name, String type, boolean required) {
    }

    public String key() {
        return method + " " + service + " " + path;
    }
}
