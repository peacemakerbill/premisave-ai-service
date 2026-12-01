package com.premisave.ai.mail;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes text safe to put inside an email. The agent writes the words of an email and a person approves them, but an email goes out
 * under the Premisave name, so nothing the model writes is trusted as markup: plain text is escaped and given paragraphs, and HTML is
 * cut down to a short list of formatting tags. Scripts, styles, forms, images, event handlers and links that are not http, https or mailto
 * are removed.
 */
public final class HtmlClean {

    private static final Set<String> ALLOWED = Set.of("p", "br", "b", "strong", "i", "em", "u", "ul", "ol", "li", "a", "h1", "h2", "h3", "h4",
            "blockquote", "pre", "code", "hr", "table", "thead", "tbody", "tr", "th", "td", "span", "div");
    private static final Set<String> VOID = Set.of("br", "hr");
    private static final Pattern DROP_WHOLE = Pattern.compile("(?is)<(script|style|head|title|template|iframe|object|embed|svg|math|noscript|form|textarea|select|button)\\b[^>]*>.*?(</\\1\\s*>|$)");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?(-->|$)");
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)((?:\"[^\"]*\"|'[^']*'|[^>\"'])*)>");
    private static final Pattern HREF = Pattern.compile("(?is)\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+");

    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
    /** Inline styles, because many mail apps ignore a style sheet. The colours of text and links come from the surrounding card and from the lnk class. */
    private static final Map<String, String> STYLE = Map.ofEntries(
            Map.entry("p", "margin:0 0 14px;"),
            Map.entry("h1", "margin:22px 0 10px;font-size:22px;line-height:1.25;font-weight:800;letter-spacing:-0.4px;"),
            Map.entry("h2", "margin:20px 0 8px;font-size:19px;line-height:1.3;font-weight:800;letter-spacing:-0.3px;"),
            Map.entry("h3", "margin:18px 0 8px;font-size:16.5px;line-height:1.35;font-weight:700;"),
            Map.entry("h4", "margin:16px 0 6px;font-size:15px;line-height:1.4;font-weight:700;"),
            Map.entry("ul", "margin:0 0 14px;padding-left:22px;"),
            Map.entry("ol", "margin:0 0 14px;padding-left:22px;"),
            Map.entry("li", "margin:0 0 6px;"),
            Map.entry("blockquote", "margin:0 0 14px;padding:4px 0 4px 14px;border-left:4px solid #F2B544;"),
            Map.entry("pre", "margin:0 0 14px;padding:12px 14px;background-color:#F6F4FD;border-radius:10px;font-family:Consolas,Menlo,monospace;font-size:13px;line-height:1.5;white-space:pre-wrap;word-break:break-word;"),
            Map.entry("code", "font-family:Consolas,Menlo,monospace;font-size:13px;background-color:#F6F4FD;padding:1px 5px;border-radius:5px;"),
            Map.entry("hr", "border:none;border-top:1px solid #E6E2F7;margin:20px 0;"),
            Map.entry("table", "border-collapse:collapse;margin:0 0 16px;width:100%;font-size:14px;"),
            Map.entry("th", "text-align:left;padding:9px 12px;border:1px solid #E6E2F7;background-color:#F6F4FD;font-weight:700;"),
            Map.entry("td", "padding:9px 12px;border:1px solid #E6E2F7;vertical-align:top;"));

    private HtmlClean() {
    }

    public static String escape(String in) {
        if (in == null || in.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(in.length() + 16);
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Plain text as paragraphs: blank lines split paragraphs, single line breaks stay, and web addresses become links. */
    public static String paragraphs(String text) {
        String t = normalize(text);
        if (t.isBlank()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String para : t.strip().split("\n{2,}")) {
            String p = para.strip();
            if (p.isEmpty()) {
                continue;
            }
            out.append("<p style=\"").append(STYLE.get("p")).append("\">").append(link(p).replace("\n", "<br>")).append("</p>");
        }
        return out.toString();
    }

    /** Escapes [text] and turns http and https addresses into links. */
    static String link(String text) {
        Matcher m = URL.matcher(text);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String url = m.group();
            String trail = "";
            while (!url.isEmpty() && ".,;:!?)]}".indexOf(url.charAt(url.length() - 1)) >= 0) {
                trail = url.charAt(url.length() - 1) + trail;
                url = url.substring(0, url.length() - 1);
            }
            out.append(escape(text.substring(last, m.start())));
            out.append(anchor(url, escape(url))).append(escape(trail));
            last = m.end();
        }
        return out.append(escape(text.substring(last))).toString();
    }

    private static String anchor(String href, String inner) {
        return "<a class=\"lnk\" href=\"" + escape(href) + "\" target=\"_blank\" rel=\"noopener noreferrer\" style=\"color:#4A3FDB;font-weight:600;text-decoration:underline;word-break:break-all;\">" + inner + "</a>";
    }

    /** HTML cut down to formatting tags. Anything else is dropped and its text kept. */
    public static String clean(String html) {
        String s = normalize(html);
        if (s.isBlank()) {
            return "";
        }
        s = DROP_WHOLE.matcher(s).replaceAll("");
        s = COMMENT.matcher(s).replaceAll("");
        StringBuilder out = new StringBuilder();
        Deque<String> open = new ArrayDeque<>();
        Matcher m = TAG.matcher(s);
        int last = 0;
        while (m.find()) {
            out.append(text(s.substring(last, m.start())));
            last = m.end();
            boolean closing = !m.group(1).isEmpty();
            String name = m.group(2).toLowerCase(Locale.ROOT);
            if (!ALLOWED.contains(name)) {
                continue;
            }
            if (closing) {
                if (open.contains(name)) {
                    while (!open.isEmpty()) {
                        String top = open.pop();
                        out.append("</").append(top).append(">");
                        if (top.equals(name)) {
                            break;
                        }
                    }
                }
                continue;
            }
            if (VOID.contains(name)) {
                out.append("<").append(name).append(style(name)).append(">");
                continue;
            }
            if ("a".equals(name)) {
                String href = safeHref(m.group(3));
                if (href == null) {
                    continue;
                }
                out.append("<a class=\"lnk\" href=\"").append(escape(href)).append("\" target=\"_blank\" rel=\"noopener noreferrer\" style=\"color:#4A3FDB;font-weight:600;text-decoration:underline;\">");
                open.push(name);
                continue;
            }
            out.append("<").append(name).append(style(name)).append(">");
            open.push(name);
        }
        out.append(text(s.substring(last)));
        while (!open.isEmpty()) {
            out.append("</").append(open.pop()).append(">");
        }
        return out.toString();
    }

    /** Dark mode hooks: a table, code or rule in a message gets a class the layout recolours when the reader uses a dark theme. */
    private static final Map<String, String> CLASS = Map.of("th", "mth", "td", "mtd", "pre", "mtc", "code", "mtc", "hr", "mthr");

    private static String style(String tag) {
        String st = STYLE.get(tag);
        String cls = CLASS.get(tag);
        return (cls == null ? "" : " class=\"" + cls + "\"") + (st == null ? "" : " style=\"" + st + "\"");
    }

    /** A text run between tags: stray angle brackets are escaped and entities that are already there are kept. */
    private static String text(String run) {
        return run.replace("<", "&lt;").replace(">", "&gt;").replaceAll("&(?![A-Za-z][A-Za-z0-9]{1,31};|#\\d{1,7};|#[xX][0-9A-Fa-f]{1,6};)", "&amp;");
    }

    private static String safeHref(String attributes) {
        Matcher m = HREF.matcher(attributes == null ? "" : attributes);
        if (!m.find()) {
            return null;
        }
        String raw = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
        String v = raw.replace("&amp;", "&").strip();
        String lower = v.toLowerCase(Locale.ROOT);
        boolean ok = (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) && v.length() <= 2000;
        if (!ok) {
            return null;
        }
        for (int i = 0; i < v.length(); i++) {
            if (Character.isISOControl(v.charAt(i)) || Character.isWhitespace(v.charAt(i))) {
                return null;
            }
        }
        return v;
    }

    /** HTML reduced to plain text, for the plain text half of an email. */
    public static String toText(String html) {
        String s = normalize(html);
        s = DROP_WHOLE.matcher(s).replaceAll("");
        s = COMMENT.matcher(s).replaceAll("");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?i)</(p|div|h[1-6]|tr|blockquote|pre|ul|ol)>", "\n\n").replaceAll("(?i)<li\\b[^>]*>", "\n- ")
                .replaceAll("(?i)</t[dh]>", "\t").replaceAll("(?i)<hr\\s*/?>", "\n----\n");
        s = TAG.matcher(s).replaceAll("");
        s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
        return s.replaceAll("[ \t]+\n", "\n").replaceAll("\n{3,}", "\n\n").strip();
    }

    /** Line endings made the same, control characters removed. */
    static String normalize(String in) {
        if (in == null) {
            return "";
        }
        return in.replace("\r\n", "\n").replace('\r', '\n').replaceAll("[\\p{Cntrl}&&[^\n\t]]", "");
    }
}
