package com.premisave.ai.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the emails Premisave AI sends. Each email has two files in {@code resources/templates/email}: {@code name.html} (the part inside the
 * shared card in {@code layout.html}) and {@code name.txt} (the plain text version, inside {@code layout.txt}). Mail apps that cannot show HTML,
 * and spam filters, use the plain text half.
 *
 * Same syntax as the auth service's templates:
 *
 *   {{name}}                 value, escaped in the HTML version
 *   {{{name}}}               value inserted as it is (only for fragments built here, never for anything a person or the model typed)
 *   {{#name}} ... {{/name}}  block shown only when the value is not empty
 */
@Component
public class EmailTemplates {

    /** One line of a key and value table. */
    public record Row(String label, String value) {
    }

    /** An email ready to send. */
    public record Rendered(String html, String text) {
    }

    private static final Pattern CONDITIONAL = Pattern.compile("\\{\\{#(\\w+)}}(.*?)\\{\\{/\\1}}", Pattern.DOTALL);
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\{(\\w+)}}}|\\{\\{(\\w+)}}");

    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Helvetica Neue',Helvetica,Arial,sans-serif";

    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private final String support;

    public EmailTemplates(@Value("${ai.email.support:${spring.mail.username:}}") String support) {
        this.support = support == null ? "" : support.trim();
    }

    /**
     * Renders one email. {@code vars} are escaped in the HTML version. Fragments that are already safe go in {@code rawHtml}, with their plain text
     * twins in the matching entry of {@code rawText}, under the same name.
     */
    public Rendered render(String template, Map<String, String> vars, List<Row> rows, Map<String, String> rawHtml, Map<String, String> rawText) {
        Map<String, String> base = new HashMap<>();
        base.put("appName", "Premisave");
        base.put("supportEmail", support.isEmpty() ? "support@premisave.com" : support);
        base.put("year", String.valueOf(Year.now().getValue()));
        base.put("preheader", "");
        base.putAll(vars);

        Map<String, String> htmlVars = new HashMap<>(base);
        htmlVars.put("detailsHtml", detailsHtml(rows));
        if (rawHtml != null) {
            htmlVars.putAll(rawHtml);
        }
        String content = apply(load(template + ".html"), htmlVars, true);
        Map<String, String> layoutVars = new HashMap<>(htmlVars);
        layoutVars.put("body", content);
        String html = apply(load("layout.html"), layoutVars, true);

        Map<String, String> textVars = new HashMap<>(base);
        textVars.put("detailsText", detailsText(rows));
        if (rawText != null) {
            textVars.putAll(rawText);
        }
        String body = apply(load(template + ".txt"), textVars, false);
        Map<String, String> layoutText = new HashMap<>(textVars);
        layoutText.put("body", body.strip());
        String text = apply(load("layout.txt"), layoutText, false).replaceAll("\n{3,}", "\n\n").strip() + "\n";
        return new Rendered(html, text);
    }

    public Rendered render(String template, Map<String, String> vars, List<Row> rows) {
        return render(template, vars, rows, Map.of(), Map.of());
    }

    static String apply(String template, Map<String, String> vars, boolean html) {
        // Conditional blocks are settled on the template itself, before any value goes in.
        Matcher cond = CONDITIONAL.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (cond.find()) {
            String value = vars.get(cond.group(1));
            cond.appendReplacement(sb, Matcher.quoteReplacement(value == null || value.isBlank() ? "" : cond.group(2)));
        }
        cond.appendTail(sb);
        // All placeholders in one pass, so an inserted value is never searched for placeholders again.
        Matcher token = TOKEN.matcher(sb.toString());
        StringBuilder out = new StringBuilder();
        while (token.find()) {
            boolean raw = token.group(1) != null;
            String value = vars.getOrDefault(raw ? token.group(1) : token.group(2), "");
            String replacement = html ? (raw ? value : HtmlClean.escape(value)) : stripControl(value);
            token.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        token.appendTail(out);
        return out.toString();
    }

    /** The key and value card: one soft rounded table, one row per detail. */
    static String detailsHtml(List<Row> rows) {
        List<Row> shown = shown(rows);
        if (shown.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder("<table role=\"presentation\" class=\"soft\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"margin:20px 0;background-color:#F6F4FD;border:1px solid #E6E2F7;border-radius:14px;\">");
        for (int i = 0; i < shown.size(); i++) {
            Row row = shown.get(i);
            String border = i == shown.size() - 1 ? "none" : "1px solid #E6E2F7";
            out.append("<tr><td class=\"rk line\" style=\"padding:12px 18px;width:36%;vertical-align:top;font-family:").append(FONT)
                    .append(";font-size:11.5px;letter-spacing:0.6px;text-transform:uppercase;color:#7A77A3;border-bottom:").append(border).append(";\">")
                    .append(HtmlClean.escape(row.label()))
                    .append("</td><td class=\"rv line\" style=\"padding:12px 18px;vertical-align:top;font-family:").append(FONT)
                    .append(";font-size:14px;line-height:1.5;font-weight:600;color:#15123A;border-bottom:").append(border).append(";word-break:break-word;\">")
                    .append(HtmlClean.escape(row.value()).replace("\n", "<br>"))
                    .append("</td></tr>");
        }
        return out.append("</table>").toString();
    }

    static String detailsText(List<Row> rows) {
        StringBuilder out = new StringBuilder();
        for (Row row : shown(rows)) {
            out.append(stripControl(row.label())).append(": ").append(stripControl(row.value())).append("\n");
        }
        return out.toString().stripTrailing();
    }

    private static List<Row> shown(List<Row> rows) {
        return rows == null ? List.of() : rows.stream().filter(r -> r.value() != null && !r.value().isBlank() && r.label() != null).toList();
    }

    private static String stripControl(String value) {
        return value == null ? "" : value.replaceAll("[\\p{Cntrl}&&[^\n]]", " ");
    }

    private String load(String file) {
        return cache.computeIfAbsent(file, f -> {
            try (InputStream in = EmailTemplates.class.getResourceAsStream("/templates/email/" + f)) {
                if (in == null) {
                    throw new IllegalStateException("Email template missing: " + f);
                }
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("Email template unreadable: " + f, e);
            }
        });
    }
}
