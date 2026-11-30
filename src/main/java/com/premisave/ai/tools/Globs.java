package com.premisave.ai.tools;

import java.util.regex.Pattern;

/** Path patterns for the blocked list: * is anything inside one part of the path, ** is anything at all. */
final class Globs {

    private Globs() {
    }

    static boolean matches(String pattern, String path) {
        StringBuilder rx = new StringBuilder("^");
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '*') {
                if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '*') {
                    rx.append(".*");
                    i++;
                    if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '/') {
                        // "**/x" also matches "x" at the start
                        rx.setLength(rx.length() - 2);
                        rx.append("(?:.*/)?");
                        i++;
                    }
                } else {
                    rx.append("[^/]*");
                }
            } else {
                rx.append(Pattern.quote(String.valueOf(c)));
            }
        }
        rx.append("$");
        return Pattern.compile(rx.toString(), Pattern.CASE_INSENSITIVE).matcher(path).matches();
    }
}
