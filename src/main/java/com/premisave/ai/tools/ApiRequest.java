package com.premisave.ai.tools;

import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import tools.jackson.databind.JsonNode;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A call to a service as the model wrote it, checked and put in order: the {placeholders} of the path filled from path_params,
 * a query string in the path moved into the query, and anything that could point somewhere else refused. [error] is set when
 * the call cannot be made.
 */
public record ApiRequest(String service, String method, String path, Map<String, String> query, JsonNode body, String error) {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    public static ApiRequest parse(JsonNode in) {
        String service = Text.lower(Js.str(in, "service"));
        String method = Text.upper(Js.str(in, "method"));
        String raw = Text.trim(Js.str(in, "path"));
        Map<String, String> query = new LinkedHashMap<>();
        if (!ServiceRegistry.IDS.contains(service)) {
            return failed(service, method, raw, "service must be one of " + String.join(", ", ServiceRegistry.IDS) + ".");
        }
        if (method.isEmpty()) {
            return failed(service, method, raw, "method is required (GET, POST, PUT, PATCH or DELETE).");
        }
        if (raw.isEmpty() || raw.charAt(0) != '/' || raw.startsWith("//") || raw.contains("://") || raw.contains("..") || raw.contains("\\") || raw.contains("#") || beforeQuery(raw).contains(";") || beforeQuery(raw).contains("%")) {
            return failed(service, method, raw, "path must start with / and be a path on that service, for example /wallet/balance.");
        }
        String path = raw;
        int q = path.indexOf('?');
        if (q >= 0) {
            for (String pair : path.substring(q + 1).split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String k = decode(eq < 0 ? pair : pair.substring(0, eq));
                String v = eq < 0 ? "" : decode(pair.substring(eq + 1));
                query.put(k, v);
            }
            path = path.substring(0, q);
        }
        JsonNode params = in.path("path_params");
        Matcher m = PLACEHOLDER.matcher(path);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = Js.str(params, m.group(1));
            if (value.isEmpty()) {
                return failed(service, method, raw, "path_params is missing a value for {" + m.group(1) + "}.");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20")));
        }
        m.appendTail(out);
        path = out.toString();
        String lowered = path.toLowerCase(java.util.Locale.ROOT);
        if (path.contains("..") || path.contains("//") || lowered.contains("%2e") || lowered.contains("%2f") || lowered.contains("%5c") || lowered.contains("%00")) {
            return failed(service, method, raw, "A value in path_params has characters that cannot be part of a path (such as .. or /). Use the plain id.");
        }
        if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        JsonNode queryNode = in.path("query");
        if (Js.isObject(queryNode)) {
            for (Map.Entry<String, JsonNode> e : queryNode.properties()) {
                JsonNode v = e.getValue();
                if (v.isNull() || v.isMissingNode()) {
                    continue;
                }
                if (v.isArray()) {
                    StringBuilder list = new StringBuilder();
                    for (int i = 0; i < v.size(); i++) {
                        if (i > 0) {
                            list.append(',');
                        }
                        list.append(Js.str(v.get(i)));
                    }
                    query.put(e.getKey(), list.toString());
                } else {
                    query.put(e.getKey(), v.isString() ? v.asString() : Js.write(v));
                }
            }
        }
        JsonNode body = in.path("body");
        return new ApiRequest(service, method, path, query, body.isMissingNode() || body.isNull() ? null : body, null);
    }

    private static String beforeQuery(String raw) {
        int q = raw.indexOf('?');
        return q < 0 ? raw : raw.substring(0, q);
    }

    private static ApiRequest failed(String service, String method, String path, String error) {
        return new ApiRequest(service, method, path, Map.of(), null, error);
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    /** The call as one line for the person: the method, service, path and what is sent. */
    public String describe() {
        StringBuilder sb = new StringBuilder(method).append(' ').append(service).append(path);
        if (!query.isEmpty()) {
            sb.append(" ? ").append(query);
        }
        if (body != null) {
            sb.append("  body ").append(Text.clip(Js.write(body), 700));
        }
        return sb.toString();
    }
}
