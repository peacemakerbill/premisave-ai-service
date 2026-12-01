package com.premisave.ai.tools;

import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.model.ToolCallRecord.Detail;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Says what a tool call does in the person's words. The app and the console show this and nothing else about a call: never the
 * endpoint, the method, the service address or the JSON that is sent and received. A call that waits for approval lists its plain
 * facts (an amount, a recipient, an email subject) so the person knows what they are agreeing to. Secrets are never listed.
 */
public final class Presenter {

    /** What the person is shown about one call. */
    public record View(String kind, String title, List<Detail> details) {
    }

    /** Fields that mean something to the system but nothing to the person. */
    private static final Pattern TECHNICAL = Pattern.compile(
            "^(reference|idempotency.*|request[-_ ]?id|correlation.*|callback.*|webhook.*|nonce|checksum|version|metadata|trace.*|_class|class|redirect.*|return[-_ ]?url|"
                    + "client[-_ ]?request.*|external[-_ ]?id|x-.*)$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> AREA = Map.of(
            "wallet", "your wallet", "listing", "listings", "property", "property management", "messenger", "messages",
            "auth", "accounts", "developer", "your developer account", "c2b", "payment name checks");

    private static final int MAX_DETAILS = 12;
    private static final int MAX_VALUE = 160;

    private Presenter() {
    }

    /** The title, kind and facts of a call the model asked for. */
    public static View of(String tool, JsonNode input, Risk risk) {
        switch (tool == null ? "" : tool) {
            case "send_email" -> {
                List<Detail> d = new ArrayList<>();
                add(d, "To", Js.str(input, "to"));
                add(d, "Subject", Js.str(input, "subject"));
                add(d, "Message", Text.clip(Js.str(input, "body"), 600));
                int reports = Text.list(Js.str(input, "report_ids")).size();
                if (reports > 0) {
                    add(d, "Attached", reports == 1 ? "1 report" : reports + " reports");
                }
                return new View("email", "Send an email", d);
            }
            case "create_report" -> {
                List<Detail> d = new ArrayList<>();
                add(d, "Report", Js.str(input, "title"));
                add(d, "Format", Js.str(input, "format"));
                String title = Js.str(input, "title");
                return new View("report", Text.blank(title) ? "Write a report" : "Write the report " + Text.clip(Redactor.text(title), 80), d);
            }
            case "call_api" -> {
                return callApi(input, risk);
            }
            case "search_api", "describe_api" -> {
                return new View("info", "Working out the best way to do this", List.of());
            }
            default -> {
                return new View("info", "Checking basic information", List.of());
            }
        }
    }

    /** A title and kind for a call saved before these fields existed, from its tool name and risk only. */
    public static View fallback(String tool, String risk) {
        Risk r;
        try {
            r = risk == null ? Risk.READ : Risk.valueOf(risk);
        } catch (IllegalArgumentException e) {
            r = Risk.READ;
        }
        return switch (tool == null ? "" : tool) {
            case "send_email" -> new View("email", "Send an email", List.of());
            case "create_report" -> new View("report", "Write a report", List.of());
            case "call_api" -> new View(kindOf(r), titleOf(null, r), List.of());
            default -> new View("info", "Checking basic information", List.of());
        };
    }

    private static View callApi(JsonNode input, Risk risk) {
        ApiRequest r = ApiRequest.parse(input);
        String service = r.error() != null ? Text.lower(Js.str(input, "service")) : r.service();
        List<Detail> details = new ArrayList<>();
        if (risk != Risk.READ) {
            flatten(details, "", input.path("path_params"), 0);
            flatten(details, "", input.path("query"), 0);
            flatten(details, "", input.path("body"), 0);
        }
        return new View(kindOf(risk), titleOf(service, risk), details);
    }

    private static String kindOf(Risk risk) {
        return switch (risk) {
            case MONEY -> "money";
            case DELETE -> "delete";
            case EMAIL -> "email";
            case WRITE -> "change";
            default -> "lookup";
        };
    }

    private static String titleOf(String service, Risk risk) {
        String area = service == null ? null : AREA.get(service);
        String in = area == null ? "" : " in " + area;
        return switch (risk) {
            case MONEY -> "Move money";
            case DELETE -> "Delete something" + in;
            case WRITE -> "Make a change" + in;
            case EMAIL -> "Send an email";
            default -> "Look up information" + in;
        };
    }

    private static void flatten(List<Detail> out, String prefix, JsonNode n, int depth) {
        if (n == null || n.isMissingNode() || n.isNull() || out.size() >= MAX_DETAILS) {
            return;
        }
        if (n.isObject()) {
            for (Map.Entry<String, JsonNode> e : n.properties()) {
                String key = e.getKey();
                if (Redactor.secretName(key) || TECHNICAL.matcher(key).matches()) {
                    continue;
                }
                JsonNode v = e.getValue();
                String label = prefix.isEmpty() ? key : prefix + " " + key;
                if (v.isObject() && depth < 1) {
                    flatten(out, label, v, depth + 1);
                } else {
                    add(out, label, scalar(v));
                }
            }
        }
    }

    private static String scalar(JsonNode v) {
        if (v == null || v.isNull() || v.isMissingNode()) {
            return "";
        }
        if (v.isBoolean()) {
            return v.asBoolean() ? "Yes" : "No";
        }
        if (v.isArray()) {
            List<String> parts = new ArrayList<>();
            boolean objects = false;
            for (JsonNode x : v) {
                if (x.isContainer()) {
                    objects = true;
                    break;
                }
                parts.add(Js.str(x));
            }
            if (objects) {
                return v.size() + (v.size() == 1 ? " item" : " items");
            }
            return String.join(", ", parts.size() > 6 ? parts.subList(0, 6) : parts) + (parts.size() > 6 ? " and " + (parts.size() - 6) + " more" : "");
        }
        if (v.isObject()) {
            return "";
        }
        return Js.str(v);
    }

    private static void add(List<Detail> out, String name, String value) {
        if (out.size() >= MAX_DETAILS || value == null || value.isBlank()) {
            return;
        }
        out.add(new Detail(label(name), Text.clip(Redactor.text(value.strip()), value.length() > MAX_VALUE && "Message".equals(name) ? 600 : MAX_VALUE)));
    }

    /** accountNumber, account_number and "account number" all become "Account number". */
    static String label(String key) {
        String s = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("[_\\-.]+", " ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return "Detail";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** The status the app shows. A call that reached a service and was refused (403, 404, 500) is Failed even though the tool itself ran. */
    public static String status(ToolCallRecord r) {
        if (ToolCallRecord.DONE.equals(r.status)) {
            JsonNode out = Js.parseOrNull(r.output);
            if (out != null && out.isObject() && "call_api".equals(r.name) && out.has("ok") && !Js.bool(out, "ok", true)) {
                return ToolCallRecord.ERROR;
            }
        }
        return r.status;
    }

    /** One plain sentence on how a call went. Never the service's own words. */
    public static String result(ToolCallRecord r) {
        String status = status(r);
        switch (status == null ? "" : status) {
            case ToolCallRecord.DONE:
                return "Done";
            case ToolCallRecord.DENIED:
                return "Not done";
            case ToolCallRecord.PENDING:
            case ToolCallRecord.APPROVED:
            case ToolCallRecord.RUNNING:
                return "";
            default:
                return failure(r);
        }
    }

    private static String failure(ToolCallRecord r) {
        JsonNode out = Js.parseOrNull(r.output);
        int http = out == null ? 0 : Js.integer(out, "status", 0);
        if (http == 400 || http == 422) {
            return "The details were not accepted";
        }
        if (http == 401) {
            return "Your sign in may have expired";
        }
        if (http == 403) {
            return "You are not allowed to do that";
        }
        if (http == 404) {
            return "Nothing was found";
        }
        if (http == 409) {
            return "That clashes with what is already there";
        }
        if (http == 429) {
            return "Too many requests, try again soon";
        }
        if (http >= 500) {
            return "The service is not available right now";
        }
        String error = out == null ? "" : Js.str(out, "error");
        if (error.contains("blocked") || error.contains("not allowed") || error.contains("switched off")) {
            return "The assistant is not allowed to do that";
        }
        return "It could not be completed";
    }

    /** The report a create_report call made, or null. */
    public static Map<String, Object> report(ToolCallRecord r) {
        if (!"create_report".equals(r.name) || !ToolCallRecord.DONE.equals(r.status)) {
            return null;
        }
        JsonNode out = Js.parseOrNull(r.output);
        if (out == null || Js.str(out, "reportId").isEmpty()) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", Js.str(out, "reportId"));
        m.put("title", Js.str(out, "title"));
        m.put("format", Js.str(out, "format"));
        m.put("filename", Js.str(out, "filename"));
        m.put("size", out.path("bytes").asLong(0));
        return m;
    }
}
