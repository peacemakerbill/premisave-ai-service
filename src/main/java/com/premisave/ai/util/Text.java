package com.premisave.ai.util;

import java.util.List;
import java.util.Locale;

/** Small string helpers. */
public final class Text {

    private Text() {
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    public static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)) + "…";
    }

    public static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** Splits on commas and new lines, trimming and dropping empty parts. */
    public static List<String> list(String s) {
        if (blank(s)) {
            return List.of();
        }
        return java.util.Arrays.stream(s.split("[,\\n]")).map(String::trim).filter(p -> !p.isEmpty()).toList();
    }

    public static String upper(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }

    public static String lower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    /** First letters and the last four characters of a secret, enough to recognise it and nothing more. */
    public static String mask(String secret) {
        if (blank(secret)) {
            return "";
        }
        String s = secret.trim();
        if (s.length() <= 12) {
            return "••••";
        }
        return s.substring(0, 4) + "…" + s.substring(s.length() - 4);
    }
}
