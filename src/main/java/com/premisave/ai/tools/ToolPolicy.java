package com.premisave.ai.tools;

import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The rules that keep the agent safe, in one place.
 *
 * 1. Some paths are never called: other services' internals, passwords, sign in and sign out, settings, and whatever an
 *    administrator adds under Blocked paths.
 * 2. Every call is classified by what it could do (read, write, money, delete, email).
 * 3. Whether the person is asked first depends on the Ask before acting setting, with one rule that no setting can change:
 *    moving money and sending email always ask.
 */
@Component
public class ToolPolicy {

    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

    /** The last part of a POST path that marks a question rather than a change. */
    private static final Set<String> READ_WORDS = Set.of("search", "statement", "query", "quote", "estimate", "preview", "calculate", "lookup",
            "name-lookup", "validate", "check", "report", "reports", "summary", "filter", "list", "find", "convert", "stats", "export");

    /** A money word as a whole part of the path, or a whole part of a hyphenated one (resolve-payment, retry-payout, approve-reversal). */
    private static final Pattern MONEY = Pattern.compile("(^|[/-])(transfers?|deposits?|withdraw(al)?s?|disbursements?|payments?|pay|payouts?|refunds?|escrow|credit|debit|reversals?|b2c|b2b|b2-pochi|b2pochi|stk|stkpush"
            + "|checkout|settle(ment)?s?|release|disburse|top-?up|send-money|charges?|purchase|collect|deduct)([/-]|$)", Pattern.CASE_INSENSITIVE);
    /** Booking a stay takes payment and cancelling one refunds it. */
    private static final Pattern BOOKING_MONEY = Pattern.compile("^/bookings?$|/bookings?/[^/]+/(cancel|refund|pay)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_APPROVAL = Pattern.compile("/(approve|confirm|verify)(/|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_CONTEXT = Pattern.compile("(deposit|disbursement|consent|merchant|payment|transfer|withdraw)", Pattern.CASE_INSENSITIVE);

    private final SettingsService settings;

    public ToolPolicy(SettingsService settings) {
        this.settings = settings;
    }

    /** What a call to this method and path could do. */
    public Risk classify(String method, String path) {
        String m = Text.upper(method);
        String p = Text.lower(path);
        int q = p.indexOf('?');
        if (q >= 0) {
            p = p.substring(0, q);
        }
        if (m.equals("GET") || m.equals("HEAD")) {
            return Risk.READ;
        }
        String last = p.substring(p.lastIndexOf('/') + 1);
        if (m.equals("POST") && READ_WORDS.contains(last)) {
            return Risk.READ;
        }
        if (m.equals("DELETE")) {
            return Risk.DELETE;
        }
        if (MONEY.matcher(p).find() || BOOKING_MONEY.matcher(p).find() || (MONEY_APPROVAL.matcher(p).find() && MONEY_CONTEXT.matcher(p).find())) {
            return Risk.MONEY;
        }
        return Risk.WRITE;
    }

    /** Why this call is refused, or null when it may go ahead (possibly after approval). */
    public String blockedReason(String method, String path, Risk risk) {
        if (!METHODS.contains(Text.upper(method))) {
            return "That kind of request is not allowed. Use GET, POST, PUT, PATCH or DELETE.";
        }
        String clean = path;
        int q = clean.indexOf('?');
        if (q >= 0) {
            clean = clean.substring(0, q);
        }
        while (clean.length() > 1 && clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        for (String pattern : settings.list(SettingsCatalog.BLOCKED_PATHS)) {
            if (Globs.matches(pattern, clean)) {
                return "That action is blocked for the assistant. Tell the person you cannot do it, and do not look for a way around it.";
            }
        }
        if (risk == Risk.MONEY && settings.flagOff(SettingsCatalog.ALLOW_MONEY)) {
            return "Moving money through the assistant is switched off. Tell the person to do it in the app.";
        }
        return null;
    }

    /** Whether the person must approve a call of this kind first. */
    public boolean needsApproval(Risk risk) {
        if (risk == Risk.MONEY || risk == Risk.EMAIL) {
            return true;
        }
        String mode = settings.get(SettingsCatalog.CONFIRM_MODE).toUpperCase(Locale.ROOT);
        return switch (risk) {
            case WRITE -> !mode.equals("SENSITIVE") && !mode.equals("MONEY_ONLY");
            case DELETE -> !mode.equals("MONEY_ONLY");
            default -> false;
        };
    }
}
