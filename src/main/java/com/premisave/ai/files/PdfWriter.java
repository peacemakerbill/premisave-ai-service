package com.premisave.ai.files;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Lays Markdown blocks out on A4 pages and writes a real PDF with nothing but the JDK. Text uses the standard Helvetica and Courier fonts, so
 * the file is small and opens anywhere, and characters outside Western European text show as "?".
 */
final class PdfWriter {

    static final int MAX_PAGES = 200;

    private static final double W = 595.28;
    private static final double H = 841.89;
    private static final double MX = 54;
    private static final double TOP = 62;
    private static final double BOTTOM = 62;
    private static final double CW = W - 2 * MX;

    private static final double[] INK = {0.11, 0.13, 0.17};
    private static final double[] MUTED = {0.40, 0.44, 0.50};
    private static final double[] BRAND = {0.07, 0.27, 0.45};
    private static final double[] LINK = {0.05, 0.33, 0.74};
    private static final double[] RULE = {0.82, 0.85, 0.88};
    private static final double[] CODE_BG = {0.95, 0.96, 0.97};
    private static final double[] HEAD_BG = {0.90, 0.93, 0.96};
    private static final double[] ZEBRA = {0.975, 0.98, 0.985};
    private static final double[] BAR = {0.62, 0.72, 0.82};

    private static final Pattern TOKEN = Pattern.compile("\\s+|\\S+");
    private static final Pattern NUMERIC = Pattern.compile("^[-+(]?\\s*([A-Za-z]{3}\\s)?[$€£]?\\s?[-+]?[\\d][\\d,.\\s]*%?\\)?$");

    private record Piece(String text, int style, String link, double width) {
        boolean space() {
            return text.equals(" ");
        }
    }

    private static final class Page {
        final StringBuilder ops = new StringBuilder();
        final List<double[]> linkBoxes = new ArrayList<>();
        final List<String> linkUris = new ArrayList<>();
    }

    private final List<Page> pages = new ArrayList<>();
    private Page cur;
    private double y;

    private PdfWriter() {
    }

    static byte[] write(String title, String subtitle, List<Md.Block> blocks) {
        return new PdfWriter().render(title == null ? "" : title, subtitle, blocks);
    }

    // ---- layout -------------------------------------------------------------------------------------------------------------

    private byte[] render(String title, String subtitle, List<Md.Block> blocks) {
        newPage();
        if (!title.isBlank()) {
            drawTitle(title.strip(), subtitle);
        }
        boolean first = true;
        for (int i = 0; i < blocks.size(); i++) {
            Md.Block b = blocks.get(i);
            Md.Block next = i + 1 < blocks.size() ? blocks.get(i + 1) : null;
            if (first && b instanceof Md.Heading h && h.level() == 1 && Md.plain(h.runs()).strip().equalsIgnoreCase(title.strip())) {
                first = false;
                continue;
            }
            first = false;
            block(b, next);
        }
        footers(title);
        return assemble(title);
    }

    private void newPage() {
        if (pages.size() >= MAX_PAGES) {
            throw new IllegalArgumentException("The document is longer than " + MAX_PAGES + " pages. Split it into several files.");
        }
        cur = new Page();
        pages.add(cur);
        y = TOP;
    }

    private void need(double h) {
        if (y + h > H - BOTTOM) {
            newPage();
        }
    }

    private void drawTitle(String title, String subtitle) {
        List<List<Piece>> lines = wrap(List.of(new Md.Run(title, true, false, false, null)), Fonts.BOLD, 22, CW);
        for (List<Piece> line : lines) {
            drawLine(line, MX, 22, 28, BRAND);
            y += 28;
        }
        if (subtitle != null && !subtitle.isBlank()) {
            y += 1;
            drawLine(wrap(List.of(new Md.Run(subtitle, false, false, false, null)), Fonts.REGULAR, 9.5, CW).get(0), MX, 9.5, 13, MUTED);
            y += 13;
        }
        y += 5;
        line(MX, H - y, W - MX, H - y, BRAND, 1.2);
        y += 14;
    }

    private void block(Md.Block b, Md.Block next) {
        if (b instanceof Md.Heading h) {
            double[] sizes = {0, 18, 14.5, 12.5, 11.5, 10.5, 10.5};
            double size = sizes[Math.min(6, Math.max(1, h.level()))];
            double lead = size * 1.3;
            List<List<Piece>> lines = wrap(h.runs(), Fonts.BOLD, size, CW);
            if (y > TOP + 1) {
                y += h.level() <= 2 ? 11 : 7;
            }
            need(lines.size() * lead + 34);
            for (List<Piece> line : lines) {
                drawLine(line, MX, size, lead, h.level() <= 2 ? BRAND : INK);
                y += lead;
            }
            if (h.level() == 1) {
                y += 2;
                line(MX, H - y, W - MX, H - y, RULE, 0.8);
                y += 4;
            }
            y += 4;
        } else if (b instanceof Md.Para p) {
            paragraph(p.runs(), Fonts.REGULAR, 10.5, MX, CW, INK, 0);
            y += 6;
        } else if (b instanceof Md.Item it) {
            double left = MX + it.depth() * 18;
            double textX = left + (it.number() > 0 ? 20 : 14);
            List<List<Piece>> lines = wrap(it.runs(), Fonts.REGULAR, 10.5, W - MX - textX);
            double lead = 10.5 * 1.38;
            for (int k = 0; k < lines.size(); k++) {
                need(lead);
                if (k == 0) {
                    String marker = it.number() > 0 ? it.number() + "." : (it.depth() == 0 ? "•" : "–");
                    double mw = Fonts.width(Fonts.REGULAR, marker, 10.5);
                    text(marker, Fonts.REGULAR, 10.5, textX - 5 - mw, H - (y + baseline(10.5, lead)), INK);
                }
                drawLine(lines.get(k), textX, 10.5, lead, INK);
                y += lead;
            }
            y += 2.5;
            if (!(next instanceof Md.Item)) {
                y += 4;
            }
        } else if (b instanceof Md.Quote q) {
            paragraph(q.runs(), Fonts.ITALIC, 10.5, MX + 14, CW - 14, MUTED, 1);
            y += 6;
        } else if (b instanceof Md.Code c) {
            code(c.text());
        } else if (b instanceof Md.Rule) {
            need(16);
            y += 7;
            line(MX, H - y, W - MX, H - y, RULE, 0.8);
            y += 9;
        } else if (b instanceof Md.Table t) {
            table(t);
        }
    }

    /** [bar] 1 draws a quote bar beside the lines. */
    private void paragraph(List<Md.Run> runs, int base, double size, double x, double width, double[] color, int bar) {
        double lead = size * 1.38;
        for (List<Piece> line : wrap(runs, base, size, width)) {
            need(lead);
            if (bar == 1) {
                rect(MX + 2, H - (y + lead), 2.5, lead, BAR);
            }
            drawLine(line, x, size, lead, color);
            y += lead;
        }
    }

    private void code(String text) {
        double size = 8.5;
        double lead = 11.6;
        int maxChars = (int) ((CW - 16) / (size * 0.6));
        List<String> rows = new ArrayList<>();
        for (String raw : text.replace("\t", "    ").split("\n", -1)) {
            String s = Fonts.simplify(raw);
            if (s.isEmpty()) {
                rows.add("");
            }
            for (int i = 0; i < s.length(); i += maxChars) {
                rows.add(s.substring(i, Math.min(s.length(), i + maxChars)));
            }
        }
        need(lead + 12);
        y += 3;
        rect(MX, H - (y + 4), CW, 4, CODE_BG);
        y += 4;
        for (String row : rows) {
            if (y + lead > H - BOTTOM) {
                newPage();
            }
            rect(MX, H - (y + lead), CW, lead, CODE_BG);
            text(row, Fonts.MONO, size, MX + 8, H - (y + baseline(size, lead)), INK);
            y += lead;
        }
        rect(MX, H - (y + 4), CW, 4, CODE_BG);
        y += 12;
    }

    private void table(Md.Table t) {
        int n = t.columns();
        if (n == 0) {
            return;
        }
        double size = 9.5;
        double lead = 12.6;
        double pad = 5;
        double[] max = new double[n];
        double[] min = new double[n];
        boolean[] numeric = new boolean[n];
        for (int c = 0; c < n; c++) {
            numeric[c] = !t.rows().isEmpty();
        }
        measure(t.header(), Fonts.BOLD, size, max, min);
        for (List<List<Md.Run>> row : t.rows()) {
            measure(row, Fonts.REGULAR, size, max, min);
            for (int c = 0; c < n; c++) {
                String s = Md.plain(row.get(c)).strip();
                if (!s.isEmpty() && !NUMERIC.matcher(s).matches()) {
                    numeric[c] = false;
                }
            }
        }
        double[] widths = new double[n];
        double sumMax = 0;
        double sumMin = 0;
        for (int c = 0; c < n; c++) {
            max[c] += 2 * pad;
            min[c] += 2 * pad;
            sumMax += max[c];
            sumMin += min[c];
        }
        if (sumMax <= CW) {
            double scale = Math.min(CW / sumMax, 1.5);
            for (int c = 0; c < n; c++) {
                widths[c] = max[c] * scale;
            }
        } else if (sumMin < CW && sumMax > sumMin) {
            for (int c = 0; c < n; c++) {
                widths[c] = min[c] + (CW - sumMin) * (max[c] - min[c]) / (sumMax - sumMin);
            }
        } else {
            for (int c = 0; c < n; c++) {
                widths[c] = CW / n;
            }
        }
        List<List<List<Piece>>> head = cellLines(t.header(), Fonts.BOLD, size, widths, pad);
        need(rowHeight(head, lead) + 2 * lead);
        y += 3;
        drawRow(head, widths, numeric, size, lead, pad, HEAD_BG, true);
        int index = 0;
        for (List<List<Md.Run>> row : t.rows()) {
            List<List<List<Piece>>> cells = cellLines(row, Fonts.REGULAR, size, widths, pad);
            double h = rowHeight(cells, lead);
            if (y + h > H - BOTTOM) {
                newPage();
                drawRow(head, widths, numeric, size, lead, pad, HEAD_BG, true);
            }
            drawRow(cells, widths, numeric, size, lead, pad, index % 2 == 1 ? ZEBRA : null, false);
            index++;
        }
        y += 10;
    }

    private void measure(List<List<Md.Run>> cells, int base, double size, double[] max, double[] min) {
        for (int c = 0; c < cells.size() && c < max.length; c++) {
            double whole = 0;
            double longest = 0;
            for (Md.Run r : cells.get(c)) {
                int st = style(r, base);
                whole += Fonts.width(st, r.text(), size);
                Matcher m = TOKEN.matcher(r.text());
                while (m.find()) {
                    if (!Character.isWhitespace(m.group().charAt(0))) {
                        longest = Math.max(longest, Fonts.width(st, m.group(), size));
                    }
                }
            }
            max[c] = Math.max(max[c], whole);
            min[c] = Math.max(min[c], Math.min(longest, 140));
        }
    }

    private List<List<List<Piece>>> cellLines(List<List<Md.Run>> cells, int base, double size, double[] widths, double pad) {
        List<List<List<Piece>>> out = new ArrayList<>();
        for (int c = 0; c < widths.length; c++) {
            List<Md.Run> runs = c < cells.size() ? cells.get(c) : List.of();
            List<List<Piece>> lines = wrap(runs, base, size, widths[c] - 2 * pad);
            if (lines.size() > 40) {
                lines = new ArrayList<>(lines.subList(0, 40));
                lines.get(39).add(new Piece("…", base, null, Fonts.width(base, "...", size)));
            }
            out.add(lines);
        }
        return out;
    }

    private double rowHeight(List<List<List<Piece>>> cells, double lead) {
        int most = 1;
        for (List<List<Piece>> c : cells) {
            most = Math.max(most, c.size());
        }
        return most * lead + 8;
    }

    private void drawRow(List<List<List<Piece>>> cells, double[] widths, boolean[] numeric, double size, double lead, double pad,
                         double[] fill, boolean header) {
        double h = rowHeight(cells, lead);
        double total = 0;
        for (double w : widths) {
            total += w;
        }
        if (fill != null) {
            rect(MX, H - (y + h), total, h, fill);
        }
        double x = MX;
        for (int c = 0; c < widths.length; c++) {
            double ly = y + 4;
            for (List<Piece> line : cells.get(c)) {
                double used = 0;
                for (Piece p : line) {
                    used += p.width();
                }
                double start = numeric[c] ? x + widths[c] - pad - used : x + pad;
                drawLineAt(line, start, ly, size, lead, header ? BRAND : INK);
                ly += lead;
            }
            x += widths[c];
        }
        line(MX, H - (y + h), MX + total, H - (y + h), header ? BRAND : RULE, header ? 1.0 : 0.5);
        y += h;
    }

    // ---- text ---------------------------------------------------------------------------------------------------------------

    private static int style(Md.Run r, int base) {
        if (r.code() || base == Fonts.MONO) {
            return Fonts.MONO;
        }
        boolean b = r.bold() || base == Fonts.BOLD || base == Fonts.BOLD_ITALIC;
        boolean i = r.italic() || base == Fonts.ITALIC || base == Fonts.BOLD_ITALIC;
        return b ? (i ? Fonts.BOLD_ITALIC : Fonts.BOLD) : (i ? Fonts.ITALIC : Fonts.REGULAR);
    }

    /** Breaks runs into lines no wider than [width]. A word wider than a whole line is cut. */
    private static List<List<Piece>> wrap(List<Md.Run> runs, int base, double size, double width) {
        List<List<Piece>> lines = new ArrayList<>();
        List<Piece> cur = new ArrayList<>();
        double used = 0;
        for (Md.Run r : runs) {
            int st = style(r, base);
            Matcher m = TOKEN.matcher(r.text().replace('\n', ' ').replace('\t', ' '));
            while (m.find()) {
                String t = m.group();
                boolean space = Character.isWhitespace(t.charAt(0));
                if (space) {
                    if (cur.isEmpty()) {
                        continue;
                    }
                    t = " ";
                }
                double w = Fonts.width(st, t, size);
                if (!space && used + w > width && !cur.isEmpty()) {
                    int j = cur.size();
                    while (j > 0 && !cur.get(j - 1).space()) {
                        j--;
                    }
                    if (j > 0) {
                        List<Piece> tail = new ArrayList<>(cur.subList(j, cur.size()));
                        List<Piece> head = new ArrayList<>(cur.subList(0, j));
                        trimEnd(head);
                        lines.add(head);
                        cur = tail;
                        used = 0;
                        for (Piece p : cur) {
                            used += p.width();
                        }
                    }
                }
                if (!space && used + w > width) {
                    StringBuilder chunk = new StringBuilder();
                    for (int k = 0; k < t.length(); k++) {
                        char ch = t.charAt(k);
                        double with = Fonts.width(st, chunk.toString() + ch, size);
                        if (used + with > width && chunk.length() > 0) {
                            cur.add(new Piece(chunk.toString(), st, r.link(), Fonts.width(st, chunk.toString(), size)));
                            lines.add(cur);
                            cur = new ArrayList<>();
                            used = 0;
                            chunk.setLength(0);
                        }
                        chunk.append(ch);
                    }
                    double cw = Fonts.width(st, chunk.toString(), size);
                    cur.add(new Piece(chunk.toString(), st, r.link(), cw));
                    used += cw;
                    continue;
                }
                cur.add(new Piece(t, st, r.link(), w));
                used += w;
            }
        }
        trimEnd(cur);
        if (!cur.isEmpty() || lines.isEmpty()) {
            lines.add(cur);
        }
        return lines;
    }

    private static void trimEnd(List<Piece> line) {
        while (!line.isEmpty() && line.get(line.size() - 1).space()) {
            line.remove(line.size() - 1);
        }
    }

    private static double baseline(double size, double lead) {
        return (lead - size) / 2 + size * 0.82;
    }

    /** Draws one line at the current y, left edge [x]. */
    private void drawLine(List<Piece> line, double x, double size, double lead, double[] color) {
        drawLineAt(line, x, y, size, lead, color);
    }

    private void drawLineAt(List<Piece> line, double x, double top, double size, double lead, double[] color) {
        double base = H - (top + baseline(size, lead));
        double cx = x;
        double linkStart = -1;
        String linkUri = null;
        for (Piece p : line) {
            boolean linked = p.link() != null;
            if (linked && linkUri != null && !linkUri.equals(p.link())) {
                addLink(linkStart, cx, base, size, linkUri);
                linkUri = null;
            }
            if (linked && linkUri == null) {
                linkStart = cx;
                linkUri = p.link();
            }
            if (!linked && linkUri != null) {
                addLink(linkStart, cx, base, size, linkUri);
                linkUri = null;
            }
            if (!p.space() || linked) {
                text(p.text(), p.style(), size, cx, base, linked ? LINK : color);
            }
            if (linked && !p.space()) {
                line(cx, base - 1.6, cx + p.width(), base - 1.6, LINK, 0.5);
            }
            cx += p.width();
        }
        if (linkUri != null) {
            addLink(linkStart, cx, base, size, linkUri);
        }
    }

    private void addLink(double x1, double x2, double base, double size, String uri) {
        cur.linkBoxes.add(new double[] {x1, base - size * 0.22, x2, base + size * 0.8});
        cur.linkUris.add(uri);
    }

    // ---- drawing primitives -------------------------------------------------------------------------------------------------

    /** [pdfY] is the baseline in PDF coordinates, measured up from the bottom of the page. */
    private void text(String s, int style, double size, double x, double pdfY, double[] color) {
        cur.ops.append("BT /F").append(style + 1).append(' ').append(num(size)).append(" Tf ").append(rgb(color, false)).append(' ')
                .append(num(x)).append(' ').append(num(pdfY)).append(" Td <")
                .append(HexFormat.of().formatHex(Fonts.encode(s))).append("> Tj ET\n");
    }

    private void rect(double x, double pdfY, double w, double h, double[] color) {
        cur.ops.append(rgb(color, false)).append(' ').append(num(x)).append(' ').append(num(pdfY)).append(' ').append(num(w)).append(' ')
                .append(num(h)).append(" re f\n");
    }

    private void line(double x1, double y1, double x2, double y2, double[] color, double width) {
        cur.ops.append(rgb(color, true)).append(' ').append(num(width)).append(" w ").append(num(x1)).append(' ').append(num(y1))
                .append(" m ").append(num(x2)).append(' ').append(num(y2)).append(" l S\n");
    }

    private static String rgb(double[] c, boolean stroke) {
        return num(c[0]) + " " + num(c[1]) + " " + num(c[2]) + (stroke ? " RG" : " rg");
    }

    private static String num(double v) {
        double r = Math.round(v * 100) / 100.0;
        if (r == Math.rint(r) && Math.abs(r) < 1e9) {
            return Long.toString((long) r);
        }
        return Double.toString(r);
    }

    private void footers(String title) {
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            cur = pages.get(i);
            line(MX, 46, W - MX, 46, RULE, 0.6);
            String right = "Page " + (i + 1) + " of " + total;
            double rw = Fonts.width(Fonts.REGULAR, right, 8);
            text(right, Fonts.REGULAR, 8, W - MX - rw, 32, MUTED);
            String left = title;
            boolean cut = false;
            while (left.length() > 1 && Fonts.width(Fonts.REGULAR, left + (cut ? "\u2026" : ""), 8) > CW - rw - 24) {
                left = left.substring(0, left.length() - 1);
                cut = true;
            }
            text(cut ? left.stripTrailing() + "\u2026" : left, Fonts.REGULAR, 8, MX, 32, MUTED);
        }
    }

    // ---- file ---------------------------------------------------------------------------------------------------------------

    private byte[] assemble(String title) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            List<Integer> offsets = new ArrayList<>();
            int fonts = 5;
            int first = 4 + fonts;
            int[] pageObj = new int[pages.size()];
            int[] contentObj = new int[pages.size()];
            int[] annotFirst = new int[pages.size()];
            int next = first;
            for (int i = 0; i < pages.size(); i++) {
                pageObj[i] = next++;
                contentObj[i] = next++;
                annotFirst[i] = next;
                next += pages.get(i).linkUris.size();
            }
            int count = next;
            for (int i = 0; i < count; i++) {
                offsets.add(0);
            }
            put(out, "%PDF-1.4\n%âãÏÓ\n");

            StringBuilder kids = new StringBuilder();
            for (int p : pageObj) {
                kids.append(p).append(" 0 R ");
            }
            object(out, offsets, 1, "<< /Type /Catalog /Pages 2 0 R >>");
            object(out, offsets, 2, "<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>");
            object(out, offsets, 3, "<< /Title <" + HexFormat.of().formatHex(("﻿" + title).getBytes(StandardCharsets.UTF_16BE))
                    + "> /Creator (Premisave) /Producer (Premisave AI) >>");
            for (int s = 0; s < fonts; s++) {
                String name = Fonts.baseName(s);
                object(out, offsets, 4 + s, "<< /Type /Font /Subtype /Type1 /BaseFont /" + name + " /Encoding /WinAnsiEncoding >>");
            }
            String res = "/Resources << /Font << /F1 4 0 R /F2 5 0 R /F3 6 0 R /F4 7 0 R /F5 8 0 R >> >>";
            for (int i = 0; i < pages.size(); i++) {
                Page pg = pages.get(i);
                StringBuilder annots = new StringBuilder();
                for (int a = 0; a < pg.linkUris.size(); a++) {
                    annots.append(annotFirst[i] + a).append(" 0 R ");
                }
                object(out, offsets, pageObj[i], "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + num(W) + " " + num(H) + "] " + res
                        + " /Contents " + contentObj[i] + " 0 R"
                        + (annots.length() > 0 ? " /Annots [" + annots + "]" : "") + " >>");
                byte[] raw = pg.ops.toString().getBytes(StandardCharsets.ISO_8859_1);
                ByteArrayOutputStream z = new ByteArrayOutputStream();
                Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
                try (DeflaterOutputStream dos = new DeflaterOutputStream(z, d)) {
                    dos.write(raw);
                } finally {
                    d.end();
                }
                stream(out, offsets, contentObj[i], "/Filter /FlateDecode", z.toByteArray());
                for (int a = 0; a < pg.linkUris.size(); a++) {
                    double[] b = pg.linkBoxes.get(a);
                    object(out, offsets, annotFirst[i] + a, "<< /Type /Annot /Subtype /Link /Rect [" + num(b[0]) + " " + num(b[1]) + " "
                            + num(b[2]) + " " + num(b[3]) + "] /Border [0 0 0] /A << /S /URI /URI (" + uri(pg.linkUris.get(a)) + ") >> >>");
                }
            }
            int xref = out.size();
            put(out, "xref\n0 " + count + "\n0000000000 65535 f \n");
            for (int i = 1; i < count; i++) {
                put(out, String.format("%010d 00000 n \n", offsets.get(i)));
            }
            put(out, "trailer\n<< /Size " + count + " /Root 1 0 R /Info 3 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void put(ByteArrayOutputStream out, String s) {
        out.writeBytes(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void object(ByteArrayOutputStream out, List<Integer> offsets, int n, String body) {
        offsets.set(n, out.size());
        put(out, n + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void stream(ByteArrayOutputStream out, List<Integer> offsets, int n, String dict, byte[] data) {
        offsets.set(n, out.size());
        put(out, n + " 0 obj\n<< " + dict + " /Length " + data.length + " >>\nstream\n");
        out.writeBytes(data);
        put(out, "\nendstream\nendobj\n");
    }

    /** A link address as an ASCII PDF string. Anything unusual is percent-encoded. */
    private static String uri(String u) {
        StringBuilder sb = new StringBuilder();
        for (byte b : u.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c <= 32 || c >= 127 || c == '(' || c == ')' || c == '\\') {
                sb.append('%').append(String.format("%02X", c));
            } else {
                sb.append((char) c);
            }
        }
        return sb.toString();
    }
}
