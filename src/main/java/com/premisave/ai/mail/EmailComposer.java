package com.premisave.ai.mail;

import com.premisave.ai.mail.EmailTemplates.Rendered;
import com.premisave.ai.mail.EmailTemplates.Row;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns what happened into the words and the look of an email. One place decides how an email from Premisave AI is introduced, so the
 * agent's emails, the receipts and the test message all read as one family.
 */
@Component
public class EmailComposer {

    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Helvetica Neue',Helvetica,Arial,sans-serif";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH);

    private final EmailTemplates templates;

    public EmailComposer(EmailTemplates templates) {
        this.templates = templates;
    }

    /** An email the agent wrote for [sender] and the person approved. With attached files it becomes a report email. */
    public Rendered message(String senderEmail, String subject, String body, boolean html, List<Attachment> files) {
        String name = nameOf(senderEmail);
        String messageHtml = html ? HtmlClean.clean(body) : HtmlClean.paragraphs(body);
        String messageText = html ? HtmlClean.toText(body) : HtmlClean.normalize(body).strip();
        boolean report = files != null && !files.isEmpty();
        List<Row> rows = new ArrayList<>();
        if (report) {
            rows.add(new Row("Attached", files.size() == 1 ? "1 file" : files.size() + " files"));
            rows.add(new Row("Total size", size(files.stream().mapToLong(f -> f.data().length).sum())));
            rows.add(new Row("Prepared by", senderEmail));
        }
        Map<String, String> vars = Map.of(
                "subject", subject == null ? "" : subject,
                "senderName", name,
                "initial", initial(name),
                "senderLine", "Sent with Premisave AI",
                "replyTo", senderEmail == null ? "" : senderEmail,
                "whyLine", (senderEmail == null || senderEmail.isBlank() ? "The sender" : senderEmail) + " used Premisave AI to write this message and approved it before it was sent.",
                "preheader", preheader(messageText, report ? "A report from " + name : "A message from " + name));
        return templates.render(report ? "report" : "message", vars, rows,
                Map.of("messageHtml", messageHtml, "attachmentsHtml", report ? attachmentsHtml(files) : ""),
                Map.of("messageText", messageText, "attachmentsText", report ? attachmentsText(files) : ""));
    }

    /** A record of an action the person approved, sent to them only when receipts are switched on. */
    public Rendered receipt(String toEmail, String title, String what, ZoneId zone, List<Row> facts, String approvedBy) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row("What", what));
        rows.add(new Row("When", WHEN.format(Instant.now().atZone(zone))));
        rows.addAll(facts);
        rows.add(new Row("Approved by", approvedBy));
        Map<String, String> vars = Map.of(
                "title", title,
                "name", nameOf(toEmail),
                "intro", "You asked Premisave AI to do this and approved it. Keep this message as your record.",
                "preheader", title + ". Here is your record.",
                "whyLine", "You get this record because action receipts are switched on for Premisave AI.");
        return templates.render("receipt", vars, rows);
    }

    /** The message the admin settings send to check the mail server login. */
    public Rendered test(String toEmail, String fromEmail) {
        List<Row> rows = List.of(new Row("From", fromEmail), new Row("To", toEmail), new Row("Sent", WHEN.format(Instant.now().atZone(ZoneId.of("Africa/Nairobi"))) + " (Nairobi)"));
        return templates.render("mail-test", Map.of("name", nameOf(toEmail), "preheader", "The mail server login works."), rows);
    }

    private static String attachmentsHtml(List<Attachment> files) {
        StringBuilder out = new StringBuilder();
        for (Attachment f : files) {
            out.append("<table role=\"presentation\" class=\"soft file\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:18px 0 0;background-color:#F6F4FD;border:1px solid #E6E2F7;border-radius:14px;\"><tr>")
                    .append("<td width=\"42\" valign=\"middle\" style=\"width:42px;padding:14px 0 14px 16px;\"><table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr>")
                    .append("<td class=\"ring\" width=\"42\" height=\"42\" align=\"center\" valign=\"middle\" bgcolor=\"#EAE7FF\" style=\"width:42px;height:42px;background-color:#EAE7FF;border-radius:11px;font-family:").append(FONT)
                    .append(";font-size:11px;line-height:42px;font-weight:800;letter-spacing:0.6px;color:#4A3FDB;\"><span class=\"ring-t\" style=\"color:#4A3FDB;\">").append(HtmlClean.escape(f.kind())).append("</span></td>")
                    .append("</tr></table></td>")
                    .append("<td valign=\"middle\" style=\"padding:14px 16px 14px 12px;font-family:").append(FONT).append(";\">")
                    .append("<div class=\"ink\" style=\"font-size:14.5px;line-height:1.35;font-weight:700;color:#15123A;word-break:break-all;\">").append(HtmlClean.escape(f.filename())).append("</div>")
                    .append("<div class=\"mu\" style=\"font-size:12.5px;line-height:1.5;color:#7A77A3;\">").append(HtmlClean.escape(f.kind())).append(" file &middot; ").append(size(f.data().length)).append(" &middot; attached to this email</div>")
                    .append("</td></tr></table>");
        }
        return out.toString();
    }

    private static String attachmentsText(List<Attachment> files) {
        StringBuilder out = new StringBuilder("Attached:\n");
        for (Attachment f : files) {
            out.append("- ").append(f.filename()).append(" (").append(size(f.data().length)).append(")\n");
        }
        return out.toString().stripTrailing();
    }

    /** "alice.mwangi@example.com" becomes "Alice Mwangi". */
    static String nameOf(String email) {
        if (email == null || email.isBlank()) {
            return "Someone at Premisave";
        }
        String local = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
        local = local.replaceAll("\\+.*$", "").replaceAll("[._\\-]+", " ").replaceAll("\\d+", "").strip();
        if (local.isEmpty()) {
            return email;
        }
        StringBuilder out = new StringBuilder();
        for (String part : local.split("\\s+")) {
            if (!part.isEmpty()) {
                out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(Locale.ROOT)).append(' ');
            }
        }
        return out.toString().strip();
    }

    static String initial(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (Character.isLetterOrDigit(name.charAt(i))) {
                return String.valueOf(Character.toUpperCase(name.charAt(i)));
            }
        }
        return "P";
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ENGLISH, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / 1048576.0);
    }

    /** The grey line a mail app shows after the subject. */
    static String preheader(String text, String fallback) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        if (t.isEmpty()) {
            return fallback;
        }
        return t.length() > 110 ? t.substring(0, 107) + "..." : t;
    }
}
