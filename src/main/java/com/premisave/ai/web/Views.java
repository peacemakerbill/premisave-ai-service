package com.premisave.ai.web;

import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.Mention;
import com.premisave.ai.files.ReportFiles;
import com.premisave.ai.model.Report;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.security.Disclosure;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.tools.Presenter;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the app is shown: plain maps. People see their own words and answers, and for each action a plain title, its kind, its facts while it
 * waits for a yes, and how it went. They never see which model answered, how many tokens it used, the endpoints that were called, or the JSON
 * that was sent and received. Administrators have the audit log and the admin screens for that.
 */
public final class Views {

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
        m.put("runError", Disclosure.shown(c.runError));
        m.put("running", Conversation.RUNNING.equals(c.runState));
        m.put("waitingApproval", Conversation.WAITING.equals(c.runState));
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
        m.put("content", "assistant".equals(c.role) ? Disclosure.scrub(c.content) : c.content);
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
        m.put("feedback", c.feedback);
        m.put("status", c.status);
        m.put("error", Disclosure.shown(c.error));
        m.put("createdAt", str(c.createdAt));
        m.put("updatedAt", str(c.updatedAt));
        m.put("editedAt", str(c.editedAt));
        return m;
    }

    /** One action of the agent, in plain words. The record's input and output stay on the server. */
    public static Map<String, Object> toolCall(ToolCallRecord r) {
        Presenter.View fallback = r.title == null || r.kind == null ? Presenter.fallback(r.name, r.risk) : null;
        boolean pending = ToolCallRecord.PENDING.equals(r.status);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id);
        m.put("kind", r.kind != null ? r.kind : fallback.kind());
        m.put("title", r.title != null ? r.title : fallback.title());
        m.put("status", Presenter.status(r));
        m.put("risk", r.risk);
        m.put("needsApproval", pending);
        List<Map<String, Object>> facts = new ArrayList<>();
        if (pending && r.details != null) {
            for (ToolCallRecord.Detail d : r.details) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("label", d.label);
                f.put("value", d.value);
                facts.add(f);
            }
        }
        m.put("details", facts);
        m.put("result", Presenter.result(r));
        m.put("auto", "auto".equals(r.approvedBy));
        Map<String, Object> report = Presenter.report(r);
        if (report != null) {
            m.put("report", report);
        }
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
        m.put("size", r.size);
        m.put("kind", ReportFiles.kind(r.format));
        m.put("contentType", ReportFiles.contentType(r.format));
        if (withContent) {
            m.put("content", r.content);
            if ("png".equals(r.format) && r.dataBase64 != null) {
                m.put("imageBase64", r.dataBase64);
            }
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
        m.put("summary", Redactor.text(a.summary));
        m.put("error", Redactor.text(a.error));
        m.put("durationMs", a.durationMs);
        m.put("createdAt", str(a.createdAt));
        return m;
    }

    /** A copy with the value of anything that looks like a password, token or key hidden. */
    public static JsonNode redact(JsonNode n) {
        return Redactor.json(n);
    }

    private static String str(java.time.Instant t) {
        return t == null ? null : t.toString();
    }
}
