package com.premisave.ai.agent;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Mention;
import com.premisave.ai.model.Report;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.security.ToolOutputGuard;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Turns the saved messages of a conversation into what the model is sent. */
final class Transcript {

    static final int MAX_FILE_CHARS = 60_000;
    static final int MAX_REPORT_CHARS = 20_000;

    private Transcript() {
    }

    /**
     * The last [limit] messages as model messages. The window always starts at a message from the person, so a tool result is
     * never cut off from the call that made it. Pictures are sent only with the latest message from the person that has some.
     */
    static List<Llm.Message> build(List<ChatMessage> all, int limit, Function<String, Optional<Attachment>> attachments,
                                   Function<String, Optional<Report>> reports, boolean images) {
        List<ChatMessage> usable = new ArrayList<>();
        for (ChatMessage m : all) {
            boolean empty = Text.blank(m.content) && m.toolCalls.isEmpty();
            if ("assistant".equals(m.role) && (("error".equals(m.status) && m.toolCalls.isEmpty()) || empty)) {
                continue;
            }
            usable.add(m);
        }
        int from = Math.max(0, usable.size() - Math.max(2, limit));
        int cut = from;
        while (from < usable.size() && !"user".equals(usable.get(from).role)) {
            from++;
        }
        if (from >= usable.size()) {
            // One long turn filled the whole window: start at the message from the person that began it.
            from = Math.min(cut, usable.size() - 1);
            while (from > 0 && !"user".equals(usable.get(from).role)) {
                from--;
            }
        }
        List<ChatMessage> window = usable.subList(from, usable.size());
        int lastWithImages = -1;
        for (int i = 0; i < window.size(); i++) {
            if ("user".equals(window.get(i).role) && hasImage(window.get(i), attachments)) {
                lastWithImages = i;
            }
        }
        List<Llm.Message> out = new ArrayList<>();
        for (int i = 0; i < window.size(); i++) {
            ChatMessage m = window.get(i);
            if ("user".equals(m.role)) {
                out.add(user(m, attachments, reports, images && i == lastWithImages));
            } else {
                List<Llm.ToolCall> calls = new ArrayList<>();
                List<Llm.ToolResult> results = new ArrayList<>();
                for (ToolCallRecord rec : m.toolCalls) {
                    JsonNode input = Js.parseOrNull(rec.input);
                    calls.add(new Llm.ToolCall(rec.id, rec.name, input != null && input.isObject() ? input : Js.object()));
                    boolean failed = ToolCallRecord.ERROR.equals(rec.status) || ToolCallRecord.DENIED.equals(rec.status);
                    boolean unfinished = ToolCallRecord.PENDING.equals(rec.status) || ToolCallRecord.APPROVED.equals(rec.status) || ToolCallRecord.RUNNING.equals(rec.status);
                    String output = unfinished ? "{\"error\":\"This call did not finish.\"}" : (Text.blank(rec.output) ? "(no output)" : ToolOutputGuard.clean(rec.output));
                    results.add(new Llm.ToolResult(rec.id, rec.name, output, failed || unfinished));
                }
                out.add(Llm.Message.assistant(Text.orEmpty(m.content), calls, m.reasoning));
                if (!results.isEmpty()) {
                    out.add(Llm.Message.tool(results));
                }
            }
        }
        return out;
    }

    private static boolean hasImage(ChatMessage m, Function<String, Optional<Attachment>> attachments) {
        for (AttachmentRef ref : m.attachments) {
            if (attachments.apply(ref.id).map(Attachment::isImage).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    private static Llm.Message user(ChatMessage m, Function<String, Optional<Attachment>> attachments, Function<String, Optional<Report>> reports, boolean images) {
        StringBuilder text = new StringBuilder(Text.orEmpty(m.content));
        List<Llm.Image> pictures = new ArrayList<>();
        for (AttachmentRef ref : m.attachments) {
            Optional<Attachment> a = attachments.apply(ref.id);
            if (a.isEmpty()) {
                text.append("\n\n[Attached file ").append(ref.name).append(" is no longer available.]");
            } else if (a.get().isImage()) {
                if (images && a.get().dataBase64 != null) {
                    pictures.add(new Llm.Image(a.get().contentType, a.get().dataBase64));
                } else {
                    text.append("\n\n[Attached picture ").append(ref.name).append(images ? "" : " (not shown again)").append("]");
                }
            } else {
                text.append("\n\n[Attached file: ").append(ref.name).append("]\n").append(ToolOutputGuard.wrapData(Text.clip(Text.orEmpty(a.get().text), MAX_FILE_CHARS))).append("\n[End of file]");
            }
        }
        if (!m.mentions.isEmpty()) {
            StringBuilder ctx = new StringBuilder();
            for (Mention t : m.mentions) {
                switch (Text.upper(t.kind)) {
                    case "SERVICE" -> ctx.append("- @").append(t.id).append(": the person wants you to work in the ").append(t.id).append(" service.\n");
                    case "PERSON" -> ctx.append("- @").append(t.label).append(": a Premisave account, userId ").append(Text.orEmpty(t.id))
                            .append(Text.blank(t.email) ? "" : ", email " + t.email).append(".\n");
                    case "REPORT" -> {
                        Optional<Report> r = reports.apply(Text.orEmpty(t.id));
                        if (r.isPresent()) {
                            ctx.append("- @").append(r.get().title).append(" (report, ").append(r.get().format).append("):\n")
                                    .append(ToolOutputGuard.wrapData(Text.clip(r.get().content, MAX_REPORT_CHARS))).append('\n');
                        }
                    }
                    default -> {
                    }
                }
            }
            if (ctx.length() > 0) {
                text.append("\n\n[Tagged by the person]\n").append(ctx);
            }
        }
        return Llm.Message.user(text.toString(), pictures);
    }
}
