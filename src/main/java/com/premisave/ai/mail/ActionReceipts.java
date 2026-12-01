package com.premisave.ai.mail;

import com.premisave.ai.mail.EmailTemplates.Rendered;
import com.premisave.ai.mail.EmailTemplates.Row;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.security.Principal;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.tools.Mailer;
import com.premisave.ai.tools.Presenter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * An email record of what the agent did for a person: money moved, something deleted, data changed. It goes only to the signed in person's own
 * address, only after the action worked, and only when an administrator switches receipts on (off by default). It lists the plain facts the
 * approval card showed, never an endpoint or a payload. A receipt that cannot be sent never disturbs the chat.
 */
@Component
public class ActionReceipts {

    private static final Logger log = LoggerFactory.getLogger(ActionReceipts.class);

    private final Mailer mailer;
    private final EmailComposer composer;
    private final SettingsService settings;

    public ActionReceipts(Mailer mailer, EmailComposer composer, SettingsService settings) {
        this.mailer = mailer;
        this.composer = composer;
        this.settings = settings;
    }

    /** True for a call that earns a receipt. */
    static boolean wanted(ToolCallRecord rec) {
        if (rec == null || !"call_api".equals(rec.name) || !ToolCallRecord.DONE.equals(Presenter.status(rec))) {
            return false;
        }
        return "MONEY".equals(rec.risk) || "DELETE".equals(rec.risk) || "WRITE".equals(rec.risk);
    }

    /** Sends the receipt of [rec] when it is wanted and switched on. Never throws. */
    public void afterRun(Principal who, ToolCallRecord rec, String timezone) {
        try {
            if (!wanted(rec) || who == null || who.email() == null || who.email().isBlank() || !on() || !mailer.configured()) {
                return;
            }
            String title = switch (String.valueOf(rec.risk)) {
                case "MONEY" -> "Premisave AI moved money for you";
                case "DELETE" -> "Premisave AI deleted something for you";
                default -> "Premisave AI made a change for you";
            };
            List<Row> facts = new ArrayList<>();
            if (rec.details != null) {
                for (ToolCallRecord.Detail d : rec.details) {
                    facts.add(new Row(d.label, d.value));
                }
            }
            String approved = rec.approvedBy == null || "auto".equals(rec.approvedBy) ? "Automatically, because your settings allow it" : rec.approvedBy;
            Rendered email = composer.receipt(who.email(), title, rec.title == null ? "An action" : rec.title, zone(timezone), facts, approved);
            mailer.send(new Mailer.Mail(null, List.of(who.email()), title, email.html(), email.text(), List.of()));
        } catch (Exception e) {
            log.warn("The receipt could not be sent: {}", e.toString());
        }
    }

    /** Off unless it says true: a missing value must never switch receipts on. */
    private boolean on() {
        return "true".equalsIgnoreCase(settings.get(SettingsCatalog.EMAIL_RECEIPTS).trim());
    }

    private static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone == null || timezone.isBlank() ? "Africa/Nairobi" : timezone);
        } catch (DateTimeException e) {
            return ZoneId.of("Africa/Nairobi");
        }
    }
}
