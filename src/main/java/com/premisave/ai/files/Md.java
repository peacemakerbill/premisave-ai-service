package com.premisave.ai.files;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Markdown the agent writes, cut into blocks that the PDF and Word writers lay out. It covers what a report needs: headings, paragraphs,
 * bold, italic, code, links, bullet and numbered lists (nested by indent), tables, quotes, code blocks and rules. Raw HTML is not understood
 * and is shown as the text it is.
 */
public final class Md {

    /** A piece of text with one look. [link] is an http, https or mailto address, or null. */
    public record Run(String text, boolean bold, boolean italic, boolean code, String link) {
        Run with(boolean b, boolean i, boolean c, String l) {
            return new Run(text, b, i, c, l);
        }
    }

    public sealed interface Block permits Heading, Para, Item, Table, Code, Quote, Rule {
    }

    public record Heading(int level, List<Run> runs) implements Block {
    }

    public record Para(List<Run> runs) implements Block {
    }

    /** One list item. [number] is 0 for a bullet. [depth] starts at 0. */
    public record Item(int depth, int number, List<Run> runs) implements Block {
    }

    public record Table(List<List<Run>> header, List<List<List<Run>>> rows) implements Block {
        public int columns() {
            return header.size();
        }
    }

    public record Code(String text) implements Block {
    }

    public record Quote(List<Run> runs) implements Block {
    }

    public record Rule() implements Block {
    }

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern BULLET = Pattern.compile("^(\\s*)([-*+])\\s+(.*)$");
    private static final Pattern NUMBERED = Pattern.compile("^(\\s*)(\\d{1,4})[.)]\\s+(.*)$");
    private static final Pattern RULE = Pattern.compile("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$");
    private static final Pattern DIVIDER = Pattern.compile("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$");
    private static final Pattern LINK_OK = Pattern.compile("^(https?://|mailto:)[^\\s<>\"']+$", Pattern.CASE_INSENSITIVE);

    private Md() {
    }

    public static List<Block> parse(String markdown) {
        List<Block> out = new ArrayList<>();
        if (markdown == null) {
            return out;
        }
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> para = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.strip();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flush(out, para);
                String fence = trimmed.substring(0, 3);
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].strip().startsWith(fence)) {
                    code.append(lines[i]).append('\n');
                    i++;
                }
                i++;
                out.add(new Code(code.length() > 0 ? code.substring(0, code.length() - 1) : ""));
                continue;
            }
            if (trimmed.isEmpty()) {
                flush(out, para);
                i++;
                continue;
            }
            Matcher h = HEADING.matcher(trimmed);
            if (h.matches()) {
                flush(out, para);
                out.add(new Heading(h.group(1).length(), inline(h.group(2))));
                i++;
                continue;
            }
            if (RULE.matcher(line).matches()) {
                flush(out, para);
                out.add(new Rule());
                i++;
                continue;
            }
            if (isTableStart(lines, i)) {
                flush(out, para);
                List<List<Run>> header = cells(lines[i]);
                i += 2;
                List<List<List<Run>>> rows = new ArrayList<>();
                while (i < lines.length && lines[i].contains("|") && !lines[i].isBlank()) {
                    List<List<Run>> row = cells(lines[i]);
                    while (row.size() < header.size()) {
                        row.add(List.of());
                    }
                    rows.add(row.subList(0, header.size()));
                    i++;
                }
                out.add(new Table(header, rows));
                continue;
            }
            Matcher b = BULLET.matcher(line);
            Matcher n = NUMBERED.matcher(line);
            if (b.matches() || n.matches()) {
                flush(out, para);
                Matcher m = b.matches() ? b : (n.reset().matches() ? n : b);
                int depth = Math.min(3, m.group(1).replace("\t", "    ").length() / 2);
                int number = m == n ? Math.max(1, Integer.parseInt(n.group(2))) : 0;
                out.add(new Item(depth, number, inline(m.group(3))));
                i++;
                continue;
            }
            if (trimmed.startsWith(">")) {
                flush(out, para);
                StringBuilder q = new StringBuilder();
                while (i < lines.length && lines[i].strip().startsWith(">")) {
                    q.append(lines[i].strip().replaceFirst("^>\\s?", "")).append(' ');
                    i++;
                }
                out.add(new Quote(inline(q.toString().strip())));
                continue;
            }
            para.add(trimmed);
            i++;
        }
        flush(out, para);
        return out;
    }

    private static void flush(List<Block> out, List<String> para) {
        if (!para.isEmpty()) {
            out.add(new Para(inline(String.join(" ", para))));
            para.clear();
        }
    }

    private static boolean isTableStart(String[] lines, int i) {
        return i + 1 < lines.length && lines[i].contains("|") && DIVIDER.matcher(lines[i + 1]).matches() && lines[i + 1].contains("-")
                && cells(lines[i]).size() >= 1 && (lines[i + 1].contains("|") || cells(lines[i]).size() > 1);
    }

    private static List<List<Run>> cells(String line) {
        String t = line.strip();
        if (t.startsWith("|")) {
            t = t.substring(1);
        }
        if (t.endsWith("|") && !t.endsWith("\\|")) {
            t = t.substring(0, t.length() - 1);
        }
        List<List<Run>> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean code = false;
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == '`') {
                code = !code;
            }
            if (c == '\\' && k + 1 < t.length() && t.charAt(k + 1) == '|') {
                cur.append('|');
                k++;
            } else if (c == '|' && !code) {
                out.add(inline(cur.toString().strip()));
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(inline(cur.toString().strip()));
        return out;
    }

    /** Bold, italic, code and links inside one line of text. */
    public static List<Run> inline(String text) {
        List<Run> out = new ArrayList<>();
        scan(text == null ? "" : text, false, false, null, out);
        return merge(out);
    }

    private static void scan(String s, boolean bold, boolean italic, String link, List<Run> out) {
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && "\\`*_{}[]()#+-.!|>~".indexOf(s.charAt(i + 1)) >= 0) {
                plain.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i) {
                    emit(plain, bold, italic, false, link, out);
                    out.add(new Run(s.substring(i + 1, end), bold, italic, true, link));
                    i = end + 1;
                    continue;
                }
            }
            if ((c == '*' || c == '_') && i + 1 < s.length() && s.charAt(i + 1) == c) {
                int end = s.indexOf("" + c + c, i + 2);
                if (end > i + 2 && wordEdge(s, i, c)) {
                    emit(plain, bold, italic, false, link, out);
                    scan(s.substring(i + 2, end), true, italic, link, out);
                    i = end + 2;
                    continue;
                }
            }
            if ((c == '*' || c == '_') && wordEdge(s, i, c)) {
                int end = closing(s, i + 1, c);
                if (end > i + 1) {
                    emit(plain, bold, italic, false, link, out);
                    scan(s.substring(i + 1, end), bold, true, link, out);
                    i = end + 1;
                    continue;
                }
            }
            if (c == '~' && i + 1 < s.length() && s.charAt(i + 1) == '~') {
                int end = s.indexOf("~~", i + 2);
                if (end > i + 2) {
                    emit(plain, bold, italic, false, link, out);
                    scan(s.substring(i + 2, end), bold, italic, link, out);
                    i = end + 2;
                    continue;
                }
            }
            if (c == '[') {
                int close = s.indexOf("](", i + 1);
                int end = close < 0 ? -1 : s.indexOf(')', close + 2);
                if (close > i && end > close) {
                    String url = s.substring(close + 2, end).strip();
                    emit(plain, bold, italic, false, link, out);
                    scan(s.substring(i + 1, close), bold, italic, LINK_OK.matcher(url).matches() ? url : null, out);
                    i = end + 1;
                    continue;
                }
            }
            if (c == 'h' && (s.startsWith("http://", i) || s.startsWith("https://", i))) {
                int end = i;
                while (end < s.length() && !Character.isWhitespace(s.charAt(end)) && "<>\"'".indexOf(s.charAt(end)) < 0) {
                    end++;
                }
                String url = s.substring(i, end);
                String trail = "";
                while (!url.isEmpty() && ".,;:!?)]}".indexOf(url.charAt(url.length() - 1)) >= 0) {
                    trail = url.charAt(url.length() - 1) + trail;
                    url = url.substring(0, url.length() - 1);
                }
                emit(plain, bold, italic, false, link, out);
                out.add(new Run(url, bold, italic, false, link != null ? link : url));
                plain.append(trail);
                i = end;
                continue;
            }
            plain.append(c);
            i++;
        }
        emit(plain, bold, italic, false, link, out);
    }

    /** An emphasis mark opens only at the start of a word, so snake_case and 3 * 4 are left alone. */
    private static boolean wordEdge(String s, int i, char c) {
        boolean before = i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1));
        boolean after = i + 1 < s.length() && !Character.isWhitespace(s.charAt(i + 1));
        return c == '*' ? after : before && after;
    }

    private static int closing(String s, int from, char c) {
        for (int k = from; k < s.length(); k++) {
            if (s.charAt(k) == c && (k + 1 >= s.length() || s.charAt(k + 1) != c) && !Character.isWhitespace(s.charAt(k - 1))
                    && (c == '*' || k + 1 >= s.length() || !Character.isLetterOrDigit(s.charAt(k + 1)))) {
                return k;
            }
        }
        return -1;
    }

    private static void emit(StringBuilder plain, boolean bold, boolean italic, boolean code, String link, List<Run> out) {
        if (plain.length() > 0) {
            out.add(new Run(plain.toString(), bold, italic, code, link));
            plain.setLength(0);
        }
    }

    private static List<Run> merge(List<Run> in) {
        List<Run> out = new ArrayList<>();
        for (Run r : in) {
            if (r.text().isEmpty()) {
                continue;
            }
            Run last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.bold() == r.bold() && last.italic() == r.italic() && last.code() == r.code()
                    && java.util.Objects.equals(last.link(), r.link())) {
                out.set(out.size() - 1, new Run(last.text() + r.text(), r.bold(), r.italic(), r.code(), r.link()));
            } else {
                out.add(r);
            }
        }
        return out;
    }

    /** The plain text of some runs. */
    public static String plain(List<Run> runs) {
        StringBuilder sb = new StringBuilder();
        for (Run r : runs) {
            sb.append(r.text());
        }
        return sb.toString();
    }
}
