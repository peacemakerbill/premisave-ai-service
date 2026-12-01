package com.premisave.ai.files;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Turns what the agent writes (Markdown tables or CSV text) into sheets of plain strings, for Excel and for clean CSV. */
final class Tabular {

    record Sheet(String name, List<String> header, List<List<String>> rows) {
    }

    private static final Pattern NUMBER = Pattern.compile("^[-+]?\\d[\\d,]*(\\.\\d+)?%?$");

    private Tabular() {
    }

    /** Every Markdown table becomes a sheet named after the heading above it. With no table the content is read as CSV, then as lines of text. */
    static List<Sheet> parse(String content, String fallbackName) {
        List<Sheet> sheets = new ArrayList<>();
        Set<String> used = new HashSet<>();
        String heading = null;
        for (Md.Block b : Md.parse(content)) {
            if (b instanceof Md.Heading h) {
                heading = Md.plain(h.runs()).strip();
            } else if (b instanceof Md.Table t) {
                List<String> header = new ArrayList<>();
                for (List<Md.Run> c : t.header()) {
                    header.add(Md.plain(c).strip());
                }
                List<List<String>> rows = new ArrayList<>();
                for (List<List<Md.Run>> r : t.rows()) {
                    List<String> row = new ArrayList<>();
                    for (List<Md.Run> c : r) {
                        row.add(Md.plain(c).strip());
                    }
                    rows.add(row);
                }
                String name = heading != null && !heading.isBlank() ? heading : "Sheet " + (sheets.size() + 1);
                sheets.add(new Sheet(sheetName(name, used), header, rows));
            }
        }
        if (!sheets.isEmpty()) {
            return sheets;
        }
        List<List<String>> csv = csv(content);
        if (csv != null && csv.size() >= 2) {
            return List.of(new Sheet(sheetName(fallbackName, used), csv.get(0), csv.subList(1, csv.size())));
        }
        List<List<String>> lines = new ArrayList<>();
        for (String line : content.replace("\r\n", "\n").split("\n")) {
            if (!line.isBlank()) {
                lines.add(List.of(line.strip()));
            }
        }
        return List.of(new Sheet(sheetName(fallbackName, used), List.of("Text"), lines));
    }

    /** A sheet name Excel accepts: at most 31 characters, none of []:*?/\ and not empty or repeated. */
    static String sheetName(String raw, Set<String> used) {
        String n = raw == null ? "" : raw.replaceAll("[\\[\\]:*?/\\\\]", " ").replaceAll("\\s+", " ").strip();
        n = n.replaceAll("^'+|'+$", "");
        if (n.isEmpty()) {
            n = "Sheet";
        }
        if (n.length() > 31) {
            n = n.substring(0, 31).strip();
        }
        String base = n;
        int k = 2;
        while (!used.add(n.toLowerCase(Locale.ROOT))) {
            String suffix = " " + k++;
            n = base.substring(0, Math.min(base.length(), 31 - suffix.length())) + suffix;
        }
        return n;
    }

    /** Reads CSV text, guessing the separator. Returns null when the text does not look like a table. */
    static List<List<String>> csv(String content) {
        String text = content == null ? "" : content.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        char[] candidates = {',', ';', '\t', '|'};
        char best = 0;
        int bestCount = 0;
        List<String> sample = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (!line.isBlank() && sample.size() < 12) {
                sample.add(line);
            }
        }
        if (sample.size() < 2) {
            return null;
        }
        for (char d : candidates) {
            int first = fields(sample.get(0), d).size();
            boolean same = first > 1;
            for (String line : sample) {
                same &= fields(line, d).size() == first;
            }
            if (same && first > bestCount) {
                best = d;
                bestCount = first;
            }
        }
        if (best == 0) {
            return null;
        }
        List<List<String>> rows = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (String line : text.split("\n", -1)) {
            if (!quoted && line.isBlank()) {
                continue;
            }
            cur.append(cur.length() > 0 ? "\n" : "").append(line);
            long quotes = line.chars().filter(c -> c == '"').count();
            if (quotes % 2 == 1) {
                quoted = !quoted;
            }
            if (!quoted) {
                rows.add(fields(cur.toString(), best));
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) {
            rows.add(fields(cur.toString(), best));
        }
        int width = rows.get(0).size();
        List<List<String>> out = new ArrayList<>();
        for (List<String> r : rows) {
            List<String> row = new ArrayList<>(r);
            while (row.size() < width) {
                row.add("");
            }
            out.add(row.subList(0, width));
        }
        return out;
    }

    private static List<String> fields(String line, char d) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"' && cur.length() == 0) {
                quoted = true;
            } else if (c == d) {
                out.add(cur.toString().strip());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString().strip());
        return out;
    }

    /** One sheet as CSV (UTF-8 with a byte order mark so Excel reads accents, CRLF line ends). Cells a spreadsheet could run as formulas are neutralised. */
    static String toCsv(Sheet s) {
        StringBuilder sb = new StringBuilder("﻿");
        row(sb, s.header());
        for (List<String> r : s.rows()) {
            row(sb, r);
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String c = safe(cells.get(i));
            if (c.contains(",") || c.contains("\"") || c.contains("\n") || c.contains("\r")) {
                sb.append('"').append(c.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(c);
            }
        }
        sb.append("\r\n");
    }

    /** A cell that starts with = + @ or a tab, or a minus that is not a number, would be run as a formula by a spreadsheet. A quote mark in front stops that. */
    static String safe(String cell) {
        String c = cell == null ? "" : cell;
        if (c.isEmpty()) {
            return c;
        }
        char f = c.charAt(0);
        boolean risky = f == '=' || f == '+' || f == '@' || f == '\t' || f == '\r' || (f == '-' && !NUMBER.matcher(c.strip()).matches());
        if (f == '+' && NUMBER.matcher(c.strip()).matches()) {
            risky = false;
        }
        return risky ? "'" + c : c;
    }
}
