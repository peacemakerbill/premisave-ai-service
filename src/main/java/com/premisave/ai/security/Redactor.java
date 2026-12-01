package com.premisave.ai.security;

import com.premisave.ai.util.Js;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hides secrets. Whatever a service answers is cleaned here before the model reads it, before it is saved and before anyone sees it,
 * so a password, a token or a key that a service happens to return can never be repeated by the agent, even when someone tricks it.
 *
 * Two things are looked for: the NAME of a field (password, token, apiKey and similar) and the SHAPE of a value (a JWT, a provider key,
 * a connection string with a password, a private key, a password hash, a card number).
 */
public final class Redactor {

    public static final String MASK = "[hidden]";

    /** Field names whose value is a secret. */
    private static final Pattern SECRET_NAME = Pattern.compile(
            "pass(word|wd|phrase|code)?|pwd|secret|token|api[-_ ]?key|apikey|access[-_ ]?key|private[-_ ]?key|client[-_ ]?secret|credential|"
                    + "authorization|bearer|jwt|signature|security[-_ ]?code|passkey|consumer[-_ ]?(key|secret)|webhook[-_ ]?secret|"
                    + "backup[-_ ]?codes?|recovery[-_ ]?codes?|mfa|totp|one[-_ ]?time|^pin$|^otp$|^cvv2?$|^cvc$|card[-_ ]?number|^pan$|"
                    + "salt|hash(ed)?|session[-_ ]?id|cookie",
            Pattern.CASE_INSENSITIVE);

    /** Names that look secret but only describe one: tokenType, tokenId, hasPassword, passwordSet, expiresIn. */
    private static final Pattern NOT_A_SECRET = Pattern.compile(
            "(id|type|name|status|count|length|expires\\w*|expiry|expired|enabled|required|verified|valid|used|set|changed|updated|created|at|ttl|policy|"
                    + "hint|label|prefix|last4|lastfour|masked)$|^(has|is|can|must|needs)[A-Z_].*",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{4,}\\b");
    private static final Pattern BEARER = Pattern.compile("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{16,}");
    private static final Pattern PROVIDER_KEY = Pattern.compile(
            "\\b(sk-ant-[A-Za-z0-9_-]{16,}|sk-proj-[A-Za-z0-9_-]{16,}|sk-[A-Za-z0-9_-]{24,}|github_pat_[A-Za-z0-9_]{20,}|gh[pousr]_[A-Za-z0-9]{20,}|"
                    + "AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|xox[abprs]-[A-Za-z0-9-]{10,}|sk_(live|test)_[A-Za-z0-9]{16,}|rk_(live|test)_[A-Za-z0-9]{16,}|"
                    + "pk_live_[A-Za-z0-9]{16,}|whsec_[A-Za-z0-9]{16,}|FLWSECK[_-][A-Za-z0-9_-]{8,}|SG\\.[A-Za-z0-9_-]{16,}\\.[A-Za-z0-9_-]{16,})");
    private static final Pattern URL_PASSWORD = Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]{1,15}://[^\\s:/@]+):([^\\s@/]{1,200})@");
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(-----END [A-Z ]*PRIVATE KEY-----|$)");
    private static final Pattern PASSWORD_HASH = Pattern.compile("\\$2[abxy]?\\$\\d{2}\\$[./A-Za-z0-9]{50,}|\\$argon2[a-z]*\\$[^\\s\"']{20,}|\\$pbkdf2[^\\s\"']{20,}");
    private static final Pattern ASSIGNED_SECRET = Pattern.compile(
            "(?i)\\b([A-Za-z0-9_.-]*(password|passwd|secret|token|api[-_]?key|private[-_]?key)[A-Za-z0-9_.-]*)([\"']?\\s*[:=]\\s*)(\"[^\"\\n]{4,}\"|'[^'\\n]{4,}'|(?=[^\\s,;\"']*\\d)[^\\s,;\"']{8,})");
    private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){15,19}\\b");

    private Redactor() {
    }

    /** True for a field name that holds a secret. */
    public static boolean secretName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        return SECRET_NAME.matcher(name).find() && !NOT_A_SECRET.matcher(name).find();
    }

    /** Text with anything shaped like a secret hidden. Plain words are left alone. */
    public static String text(String in) {
        if (in == null || in.isEmpty()) {
            return in;
        }
        String s = PRIVATE_KEY.matcher(in).replaceAll(MASK);
        s = JWT.matcher(s).replaceAll(MASK);
        s = BEARER.matcher(s).replaceAll("$1 " + MASK);
        s = PROVIDER_KEY.matcher(s).replaceAll(MASK);
        s = PASSWORD_HASH.matcher(s).replaceAll(MASK);
        s = URL_PASSWORD.matcher(s).replaceAll("$1:" + MASK + "@");
        s = ASSIGNED_SECRET.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + m.group(3) + MASK));
        return cards(s);
    }

    /** A card number (15 to 19 digits that pass the Luhn check) keeps only its last four digits. */
    private static String cards(String in) {
        Matcher m = CARD.matcher(in);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String digits = m.group().replaceAll("[ -]", "");
            if (digits.length() >= 15 && digits.length() <= 19 && luhn(digits)) {
                out.append(in, last, m.start()).append("**** ").append(digits.substring(digits.length() - 4));
                last = m.end();
            }
        }
        return last == 0 ? in : out.append(in, last, in.length()).toString();
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        boolean second = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (second) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            second = !second;
        }
        return sum % 10 == 0;
    }

    /** A copy of the JSON with secret fields hidden and every string cleaned. */
    public static JsonNode json(JsonNode n) {
        if (n == null) {
            return null;
        }
        if (n.isObject()) {
            ObjectNode out = Js.object();
            for (Map.Entry<String, JsonNode> e : n.properties()) {
                JsonNode v = e.getValue();
                if (secretName(e.getKey()) && (v.isString() || v.isNumber()) && !Js.str(v).isBlank()) {
                    out.put(e.getKey(), MASK);
                } else {
                    out.set(e.getKey(), json(v));
                }
            }
            return out;
        }
        if (n.isArray()) {
            ArrayNode out = Js.array();
            for (JsonNode x : n) {
                out.add(json(x));
            }
            return out;
        }
        if (n.isString()) {
            return Js.tree(text(n.asString()));
        }
        return n;
    }

    /** JSON text cleaned the same way. Text that is not JSON is cleaned as plain text. */
    public static String jsonText(String in) {
        if (in == null || in.isBlank()) {
            return in;
        }
        JsonNode parsed = Js.parseOrNull(in);
        return parsed != null && parsed.isContainer() ? Js.write(json(parsed)) : text(in);
    }
}
