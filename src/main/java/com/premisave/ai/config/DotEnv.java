package com.premisave.ai.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the .env file the way most tools do, so a value can be written plain or in quotes and both work:
 * <pre>
 * MAIL_PASSWORD=abcd efgh ijkl mnop
 * MAIL_PASSWORD="abcd efgh ijkl mnop"
 * MAIL_PASSWORD='abcd efgh ijkl mnop'
 * export MAIL_PASSWORD=abcd-efgh   # a comment after the value
 * </pre>
 * Plain values end at a space followed by #. Double quotes allow \" and \\ and keep every other backslash as it is. Single
 * quotes keep everything exactly as typed. Real environment variables always win over the file. A line with no value is
 * ignored, so a fallback such as GMAIL_PASSWORD still applies when MAIL_PASSWORD= is left empty.
 *
 * <p>The values are handed to Spring as system properties before it starts, which is why they work in application.yml
 * placeholders. Values that arrive already wrapped in quotes from the shell, a service manager or {@code docker run --env-file}
 * (which keeps the quotes) are cleaned the same way.
 */
public final class DotEnv {

    private DotEnv() {
    }

    /** Loads ./.env, or the file named by DOTENV_PATH, and cleans quoted environment variables. Never throws. */
    public static void load() {
        try {
            String named = System.getenv("DOTENV_PATH");
            Path file = Path.of(named == null || named.isBlank() ? ".env" : named.trim());
            if (Files.isRegularFile(file)) {
                apply(parse(Files.readAllLines(file, StandardCharsets.UTF_8)), System.getenv());
            }
            cleanQuotedEnvironment(System.getenv());
        } catch (IOException | RuntimeException ignored) {
            // A missing or unreadable file just means the settings come from the environment and the defaults.
        }
    }

    /** Sets each value as a system property unless the environment or an earlier property already has it. */
    static void apply(Map<String, String> values, Map<String, String> environment) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (!environment.containsKey(e.getKey()) && System.getProperty(e.getKey()) == null) {
                System.setProperty(e.getKey(), e.getValue());
            }
        }
    }

    /** An environment variable such as MAIL_PASSWORD="abc" arrives with its quotes; this passes it on without them. */
    static void cleanQuotedEnvironment(Map<String, String> environment) {
        for (Map.Entry<String, String> e : environment.entrySet()) {
            String v = e.getValue();
            if (v != null && v.length() >= 2 && isQuote(v.charAt(0)) && v.charAt(v.length() - 1) == v.charAt(0)
                    && System.getProperty(e.getKey()) == null) {
                String cleaned = v.substring(1, v.length() - 1);
                if (!cleaned.isEmpty()) {
                    System.setProperty(e.getKey(), cleaned);
                }
            }
        }
    }

    /** The values of the lines of a .env file, in order. Empty values are left out. */
    public static Map<String, String> parse(List<String> lines) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (i == 0 && line.startsWith("﻿")) {
                line = line.substring(1);
            }
            line = line.strip();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            if (line.startsWith("export ") || line.startsWith("export\t")) {
                line = line.substring(7).strip();
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            if (!validKey(key)) {
                continue;
            }
            String value = value(line.substring(eq + 1));
            if (!value.isEmpty()) {
                out.put(key, value);
            }
        }
        return out;
    }

    private static String value(String raw) {
        String s = raw.stripLeading();
        if (s.isEmpty()) {
            return "";
        }
        char q = s.charAt(0);
        if (q == '\'') {
            int end = s.indexOf('\'', 1);
            return end < 0 ? s.substring(1).strip() : s.substring(1, end);
        }
        if (q == '"') {
            StringBuilder b = new StringBuilder();
            for (int i = 1; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length() && (s.charAt(i + 1) == '"' || s.charAt(i + 1) == '\\')) {
                    b.append(s.charAt(++i));
                } else if (c == '"') {
                    return b.toString();
                } else {
                    b.append(c);
                }
            }
            return b.toString().strip();
        }
        for (int i = 0; i < s.length() - 1; i++) {
            if (s.charAt(i + 1) == '#' && Character.isWhitespace(s.charAt(i))) {
                return s.substring(0, i).strip();
            }
        }
        return s.strip();
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'';
    }

    private static boolean validKey(String key) {
        char first = key.charAt(0);
        if (!(Character.isLetter(first) || first == '_')) {
            return false;
        }
        for (int i = 1; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-')) {
                return false;
            }
        }
        return true;
    }
}
