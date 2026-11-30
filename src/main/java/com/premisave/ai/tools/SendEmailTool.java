package com.premisave.ai.tools;

import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Sends an email from the Premisave mail account, always after the person approves it. */
@Component
public class SendEmailTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(SendEmailTool.class);
    private static final Pattern ADDRESS = Pattern.compile("^[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    static final int MAX_RECIPIENTS = 10;

    private final Mailer mailer;
    private final SettingsService settings;
    private final LibraryStore library;

    public SendEmailTool(Mailer mailer, SettingsService settings, LibraryStore library) {
        this.mailer = mailer;
        this.settings = settings;
        this.library = library;
    }

    @Override
    public String name() {
        return "send_email";
    }

    @Override
    public String description() {
        return "Send an email to one or more people. The person always approves it first and sees the recipients, subject and text. Replies go to the "
                + "person's own address. Write the email as the person would, and never promise anything on their behalf that they did not ask for.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .string("to", "Recipient addresses, separated by commas. At most " + MAX_RECIPIENTS + ".", true)
                .string("subject", "The subject line.", true)
                .string("body", "The text of the email.", true)
                .bool("html", "True when body is HTML. Default false (plain text).", false)
                .build();
    }

    @Override
    public boolean enabled(SettingsService s) {
        return s.flag(SettingsCatalog.TOOL_EMAIL);
    }

    @Override
    public Risk risk(JsonNode input) {
        return Risk.EMAIL;
    }

    @Override
    public String summary(JsonNode input) {
        return "Email to " + Js.str(input, "to") + ", subject \"" + Text.clip(Js.str(input, "subject"), 120) + "\"\n" + Text.clip(Js.str(input, "body"), 900);
    }

    @Override
    public String refusal(JsonNode input) {
        return check(input, settings.list(SettingsCatalog.EMAIL_DOMAINS), new ArrayList<>());
    }

    /** Why the email cannot be sent, or null. Fills [recipients] with the valid addresses. */
    static String check(JsonNode input, List<String> allowedDomains, List<String> recipients) {
        for (String a : Text.list(Js.str(input, "to"))) {
            if (!ADDRESS.matcher(a).matches()) {
                return "\"" + a + "\" is not a valid email address.";
            }
            recipients.add(a);
        }
        if (recipients.isEmpty()) {
            return "to is required.";
        }
        if (recipients.size() > MAX_RECIPIENTS) {
            return "At most " + MAX_RECIPIENTS + " recipients per email.";
        }
        if (Js.str(input, "subject").isBlank()) {
            return "subject is required.";
        }
        if (Js.str(input, "body").isBlank()) {
            return "body is required.";
        }
        if (Js.str(input, "subject").length() > 300 || Js.str(input, "body").length() > 50_000) {
            return "The email is too long.";
        }
        if (!allowedDomains.isEmpty()) {
            for (String a : recipients) {
                String domain = a.substring(a.indexOf('@') + 1).toLowerCase();
                if (allowedDomains.stream().noneMatch(d -> d.equalsIgnoreCase(domain))) {
                    return "Emails to " + domain + " are not allowed. Allowed: " + String.join(", ", allowedDomains) + ".";
                }
            }
        }
        return null;
    }

    @Override
    public ToolResult run(ToolContext ctx, JsonNode input) {
        List<String> to = new ArrayList<>();
        String problem = check(input, settings.list(SettingsCatalog.EMAIL_DOMAINS), to);
        if (problem != null) {
            return ToolResult.fail(problem);
        }
        if (!mailer.configured()) {
            return ToolResult.fail("Email is not set up on this server (MAIL_USERNAME and MAIL_PASSWORD).");
        }
        boolean html = Js.bool(input, "html", false);
        String who = ctx.principal().label();
        String footer = html
                ? "<p style=\"color:#6b7280;font-size:12px\">Sent with Premisave AI for " + escape(who) + ".</p>"
                : "\n\nSent with Premisave AI for " + who + ".";
        AuditEntry audit = new AuditEntry();
        audit.id = Ids.uuid();
        audit.userId = ctx.principal().owner();
        audit.email = ctx.principal().email();
        audit.conversationId = ctx.conversationId();
        audit.tool = name();
        audit.service = "email";
        audit.method = "SEND";
        audit.path = String.join(",", to);
        audit.risk = Risk.EMAIL.name();
        audit.approvedBy = ctx.approvedBy();
        audit.summary = Text.clip(summary(input), 900);
        audit.createdAt = Instant.now();
        long started = System.currentTimeMillis();
        try {
            mailer.send(ctx.principal().email(), to, Js.str(input, "subject"), Js.str(input, "body") + footer, html);
            audit.ok = true;
            audit.status = 200;
            return ToolResult.json(Map.of("sent", true, "to", to, "from", mailer.from()));
        } catch (Exception e) {
            audit.error = Text.clip(String.valueOf(e.getMessage()), 300);
            return ToolResult.fail("The email could not be sent: " + Text.clip(String.valueOf(e.getMessage()), 200));
        } finally {
            audit.durationMs = System.currentTimeMillis() - started;
            try {
                library.save(audit);
            } catch (RuntimeException e) {
                log.warn("Could not write the audit entry: {}", e.getMessage());
            }
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
