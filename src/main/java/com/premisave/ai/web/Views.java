package com.premisave.ai.web;

import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.Mention;
import com.premisave.ai.model.Report;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** What the app is shown: plain maps, with secrets hidden and long outputs cut. */
public final class Views {

    static final int OUTPUT_VIEW_CHARS = 8000;
    private static final Pattern SECRET_KEY = Pattern.compile("(password|passwd|secret|token|api[-_]?key|authorization|private[-_]?key)|^(pin|otp|cvv|cvc)$", Pattern.CASE_INSENSITIVE);

    private Views() {
    }

    public static Map<String, Object> conversation(Conversation c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id);
        m.put("title", c.title);
        m.put("pinned", c.pinned);
        m.put("archived", c.archived);
        m.put("preview", c.preview);
        m.put("runState", c.runState);
        m.put("runError", c.runError);
        m.put("running", Conversation.RUNNING.equals(c.runState));
        m.put("waitingApproval", Conversation.WAITING.equals(c.runState));
        m.put("lastProvider", c.lastProvider);
        m.put("lastModel", c.lastModel);
        m.put("createdAt", str(c.createdAt));
        m.put("updatedAt", str(c.updatedAt));
        return m;
    }

    public static Map<String, Object> message(ChatMessage c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id);
        m.put("conversationId", c.conversationId);
        m.put("seq", c.seq);
        m.put("turnId", c.turnId);
        m.put("role", c.role);
        m.put("content", c.content);
        List<Map<String, Object>> calls = new ArrayList<>();
        for (ToolCallRecord r : c.toolCalls) {
            calls.add(toolCall(r));
        }
        m.put("toolCalls", calls);
        List<Map<String, Object>> files = new ArrayList<>();
        for (AttachmentRef a : c.attachments) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("id", a.id);
            f.put("name", a.name);
            f.put("contentType", a.contentType);
            f.put("size", a.size);
            files.add(f);
        }
        m.put("attachments", files);
        List<Map<String, Object>> tags = new ArrayList<>();
        for (Mention t : c.mentions) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("kind", t.kind);
            f.put("id", t.id);
            f.put("label", t.label);
            f.put("email", t.email);
            f.put("picture", t.picture);
            tags.add(f);
        }
        m.put("mentions", tags);
        m.put("provider", c.provider);
        m.put("model", c.model);
        m.put("inputTokens", c.inputTokens);
        m.put("outputTokens", c.outputTokens);
        m.put("feedback", c.feedback);
        m.put("status", c.status);
        m.put("error", c.error);
        m.put("createdAt", str(c.createdAt));
        m.put("updatedAt", str(c.updatedAt));
        m.put("editedAt", str(c.editedAt));
        return m;
    }

    public static Map<String, Object> toolCall(ToolCallRecord r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id);
        m.put("name", r.name);
        m.put("status", r.status);
        m.put("risk", r.risk);
        m.put("summary", r.summary);
        m.put("needsApproval", ToolCallRecord.PENDING.equals(r.status));
        m.put("approvedBy", r.approvedBy);
        m.put("durationMs", r.durationMs);
        m.put("input", redact(Js.parseOrNull(r.input)));
        String out = r.output == null ? "" : r.output;
        boolean cut = out.length() > OUTPUT_VIEW_CHARS;
        JsonNode parsed = cut ? null : Js.parseOrNull(out);
        if (parsed != null) {
            m.put("output", redact(parsed));
        } else {
            m.put("output", cut ? out.substring(0, OUTPUT_VIEW_CHARS) : out);
        }
        m.put("outputCut", cut);
        m.put("startedAt", str(r.startedAt));
        return m;
    }

    public static Map<String, Object> report(Report r, boolean withContent) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id);
        m.put("title", r.title);
        m.put("format", r.format);
        m.put("filename", r.filename);
        m.put("conversationId", r.conversationId);
        m.put("createdAt", str(r.createdAt));
        if (withContent) {
            m.put("content", r.content);
        }
        return m;
    }

    public static Map<String, Object> audit(AuditEntry a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.id);
        m.put("userId", a.userId);
        m.put("email", a.email);
        m.put("conversationId", a.conversationId);
        m.put("tool", a.tool);
        m.put("service", a.service);
        m.put("method", a.method);
        m.put("path", a.path);
        m.put("risk", a.risk);
        m.put("status", a.status);
        m.put("ok", a.ok);
        m.put("approvedBy", a.approvedBy);
        m.put("summary", a.summary);
        m.put("error", a.error);
        m.put("durationMs", a.durationMs);
        m.put("createdAt", str(a.createdAt));
        return m;
    }

    /** A copy with the value of anything that looks like a password, token or key hidden. */
    public static JsonNode redact(JsonNode n) {
        if (n == null) {
            return null;
        }
        if (n.isObject()) {
            ObjectNode out = Js.object();
            for (Map.Entry<String, JsonNode> e : n.properties()) {
                if (SECRET_KEY.matcher(e.getKey()).find() && !e.getValue().isContainer() && !Text.blank(Js.str(e.getValue()))) {
                    out.put(e.getKey(), "••••");
                } else {
                    out.set(e.getKey(), redact(e.getValue()));
                }
            }
            return out;
        }
        if (n.isArray()) {
            ArrayNode out = Js.array();
            for (JsonNode x : n) {
                out.add(redact(x));
            }
            return out;
        }
        return n;
    }

    private static String str(java.time.Instant t) {
        return t == null ? null : t.toString();
    }
}
