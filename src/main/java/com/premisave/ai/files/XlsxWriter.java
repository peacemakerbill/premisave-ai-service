package com.premisave.ai.files;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Writes sheets as an Excel workbook (.xlsx). Numbers, percentages, money and dates are stored as real values so they can be summed and sorted,
 * and a cell that starts with = is kept as a formula only when it uses a few safe functions and refers to cells of its own sheet.
 */
final class XlsxWriter {

    static final int MAX_CELL_CHARS = 32000;
    static final int MAX_ROWS = 100_000;

    private static final Pattern PLAIN = Pattern.compile("^[-+]?\\d+(\\.\\d+)?$");
    private static final Pattern GROUPED = Pattern.compile("^([-+]?)\\(?([$€£]|[A-Z]{3}\\s|KSh\\s?|Ksh\\s?)?\\s?([-+]?)(\\d{1,3}(?:,\\d{3})+|\\d+)(\\.\\d+)?\\)?(%?)$");
    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*");
    private static final Pattern CELL = Pattern.compile("^\\$?[A-Z]{1,3}\\$?\\d{1,7}$");
    private static final Set<String> FUNCTIONS = Set.of("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA", "ROUND", "ABS", "IF", "AND", "OR", "NOT",
            "PRODUCT", "MEDIAN", "ROUNDUP", "ROUNDDOWN");

    private final Map<String, Integer> sharedStrings = new LinkedHashMap<>();
    private final Map<String, Integer> formats = new LinkedHashMap<>();
    private final List<int[]> styles = new ArrayList<>();
    private int stringRefs;

    private XlsxWriter() {
        styles.add(new int[] {0, 0});
        styles.add(new int[] {0, 1});
        styles.add(new int[] {0, 2});
    }

    static byte[] write(String title, List<Tabular.Sheet> sheets) {
        return new XlsxWriter().render(title == null ? "" : title, sheets);
    }

    private sealed interface Value permits Blank, Text, Num, Formula {
    }

    private record Blank() implements Value {
    }

    private record Text(String s) implements Value {
    }

    private record Num(double v, String format) implements Value {
    }

    private record Formula(String f) implements Value {
    }

    /** What a cell holds. Anything that is not clearly a number, date or safe formula stays text. */
    static Object classify(String raw) {
        return type(raw);
    }

    private static Value type(String raw) {
        String s = raw == null ? "" : raw.strip();
        if (s.isEmpty()) {
            return new Blank();
        }
        if (s.length() > MAX_CELL_CHARS) {
            s = s.substring(0, MAX_CELL_CHARS);
        }
        if (s.startsWith("=")) {
            return safeFormula(s.substring(1)) ? new Formula(s.substring(1).strip()) : new Text(s);
        }
        if (DATE.matcher(s).matches()) {
            try {
                long days = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), LocalDate.parse(s));
                return new Num(days, "yyyy-mm-dd");
            } catch (DateTimeParseException e) {
                return new Text(s);
            }
        }
        if (PLAIN.matcher(s).matches()) {
            String digits = s.replaceFirst("^[-+]", "");
            boolean whole = !digits.contains(".");
            boolean plus = s.startsWith("+") && whole && digits.length() >= 8;
            if (plus || (whole && ((digits.length() > 1 && digits.startsWith("0")) || digits.length() > 11)) || digits.replace(".", "").length() > 15) {
                return new Text(s);
            }
            return new Num(Double.parseDouble(s), null);
        }
        Matcher m = GROUPED.matcher(s);
        if (m.matches()) {
            boolean paren = s.startsWith("(") || s.startsWith("-(") || s.startsWith("+(");
            String digits = m.group(4);
            if (!digits.contains(",") && digits.length() > 1 && digits.startsWith("0")) {
                return new Text(s);
            }
            if (digits.replace(",", "").length() > 15) {
                return new Text(s);
            }
            String decimals = m.group(5) == null ? "" : m.group(5);
            double v = Double.parseDouble(digits.replace(",", "") + decimals);
            boolean negative = "-".equals(m.group(1)) || "-".equals(m.group(3)) || paren;
            if (negative) {
                v = -v;
            }
            String currency = m.group(2) == null ? "" : m.group(2);
            int places = Math.max(0, decimals.length() - 1);
            String zeros = places > 0 ? "." + "0".repeat(places) : "";
            if (!m.group(6).isEmpty()) {
                return new Num(v / 100, "0" + zeros + "%");
            }
            if (!currency.isEmpty()) {
                return new Num(v, "\"" + currency + "\"#,##0" + zeros);
            }
            if (digits.contains(",")) {
                return new Num(v, "#,##0" + zeros);
            }
            return new Num(v, places > 0 ? "0" + zeros : null);
        }
        return new Text(s);
    }

    /** A formula is kept only if it uses the listed functions, cell references and numbers, and nothing that could reach outside the sheet. */
    static boolean safeFormula(String f) {
        String s = f.strip();
        if (s.isEmpty() || s.length() > 500 || !s.matches("[A-Za-z0-9_:+\\-*/^(),.%<>=&$ ]+")) {
            return false;
        }
        Matcher m = IDENT.matcher(s);
        while (m.find()) {
            String id = m.group();
            int end = m.end();
            boolean call = end < s.length() && s.charAt(end) == '(';
            String up = id.toUpperCase(Locale.ROOT);
            if (call) {
                if (!FUNCTIONS.contains(up)) {
                    return false;
                }
            } else if (!CELL.matcher(id).matches() && !up.equals("TRUE") && !up.equals("FALSE")) {
                return false;
            }
        }
        int depth = 0;
        for (char c : s.toCharArray()) {
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    private byte[] render(String title, List<Tabular.Sheet> sheets) {
        Xml.Zip zip = new Xml.Zip();
        StringBuilder workbook = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><bookViews><workbookView/></bookViews><sheets>");
        StringBuilder rels = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        StringBuilder types = new StringBuilder();
        List<String> sheetXml = new ArrayList<>();
        for (int i = 0; i < sheets.size(); i++) {
            Tabular.Sheet sh = sheets.get(i);
            sheetXml.add(sheet(sh, i == 0));
            int n = i + 1;
            workbook.append("<sheet name=\"").append(Xml.esc(sh.name())).append("\" sheetId=\"").append(n).append("\" r:id=\"rId").append(n).append("\"/>");
            rels.append("<Relationship Id=\"rId").append(n)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                    .append(n).append(".xml\"/>");
            types.append("<Override PartName=\"/xl/worksheets/sheet").append(n)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        int k = sheets.size();
        workbook.append("</sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>");
        rels.append("<Relationship Id=\"rId").append(k + 1)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
                .append("<Relationship Id=\"rId").append(k + 2)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/></Relationships>");

        zip.add("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + types
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "</Types>");
        zip.add("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "</Relationships>");
        zip.add("docProps/core.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>" + Xml.esc(title) + "</dc:title><dc:creator>Premisave</dc:creator>"
                + "</cp:coreProperties>");
        zip.add("xl/workbook.xml", workbook.toString());
        zip.add("xl/_rels/workbook.xml.rels", rels.toString());
        zip.add("xl/styles.xml", stylesXml());
        for (int i = 0; i < sheetXml.size(); i++) {
            zip.add("xl/worksheets/sheet" + (i + 1) + ".xml", sheetXml.get(i));
        }
        StringBuilder sst = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"" + stringRefs + "\" uniqueCount=\""
                + sharedStrings.size() + "\">");
        for (String s : sharedStrings.keySet()) {
            sst.append("<si><t xml:space=\"preserve\">").append(Xml.esc(s)).append("</t></si>");
        }
        zip.add("xl/sharedStrings.xml", sst.append("</sst>").toString());
        return zip.finish();
    }

    private String sheet(Tabular.Sheet sh, boolean selected) {
        int cols = sh.header().size();
        for (List<String> r : sh.rows()) {
            cols = Math.max(cols, r.size());
        }
        cols = Math.max(1, Math.min(cols, 200));
        int rows = Math.min(sh.rows().size(), MAX_ROWS);
        double[] width = new double[cols];
        StringBuilder data = new StringBuilder("<sheetData>");

        data.append("<row r=\"1\">");
        for (int c = 0; c < cols; c++) {
            String h = c < sh.header().size() ? sh.header().get(c) : "";
            width[c] = Math.max(width[c], longestLine(h) + 2);
            data.append(cell(c, 1, new Text(h.strip()), 1));
        }
        data.append("</row>");
        for (int r = 0; r < rows; r++) {
            List<String> row = sh.rows().get(r);
            data.append("<row r=\"").append(r + 2).append("\">");
            for (int c = 0; c < cols; c++) {
                String raw = c < row.size() ? row.get(c) : "";
                width[c] = Math.max(width[c], longestLine(raw));
                data.append(cell(c, r + 2, type(raw), 0));
            }
            data.append("</row>");
        }
        data.append("</sheetData>");

        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>"
                + "<sheetViews><sheetView workbookViewId=\"0\"" + (selected ? " tabSelected=\"1\"" : "") + ">");
        if (rows > 0) {
            x.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/><selection pane=\"bottomLeft\"/>");
        }
        x.append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/><cols>");
        for (int c = 0; c < cols; c++) {
            double w = Math.min(60, Math.max(9, width[c] * 1.12 + 1.5));
            x.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"").append(String.format(Locale.ROOT, "%.1f", w))
                    .append("\" customWidth=\"1\"/>");
        }
        x.append("</cols>").append(data);
        if (rows > 0) {
            x.append("<autoFilter ref=\"A1:").append(col(cols - 1)).append(rows + 1).append("\"/>");
        }
        x.append("<pageMargins left=\"0.5\" right=\"0.5\" top=\"0.6\" bottom=\"0.6\" header=\"0.3\" footer=\"0.3\"/>"
                + "<pageSetup orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/></worksheet>");
        return x.toString();
    }

    private static int longestLine(String s) {
        int best = 0;
        for (String line : (s == null ? "" : s).split("\n")) {
            best = Math.max(best, line.length());
        }
        return best;
    }

    private String cell(int c, int r, Value v, int kind) {
        String ref = col(c) + r;
        if (v instanceof Blank) {
            return "<c r=\"" + ref + "\" s=\"" + (kind == 1 ? 1 : 2) + "\"/>";
        }
        if (v instanceof Text t) {
            Integer idx = sharedStrings.get(t.s());
            if (idx == null) {
                idx = sharedStrings.size();
                sharedStrings.put(t.s(), idx);
            }
            stringRefs++;
            return "<c r=\"" + ref + "\" s=\"" + (kind == 1 ? 1 : 2) + "\" t=\"s\"><v>" + idx + "</v></c>";
        }
        if (v instanceof Num n) {
            return "<c r=\"" + ref + "\" s=\"" + numberStyle(n.format()) + "\"><v>" + number(n.v()) + "</v></c>";
        }
        return "<c r=\"" + ref + "\" s=\"" + numberStyle(null) + "\"><f>" + Xml.esc(((Formula) v).f()) + "</f></c>";
    }

    private static String number(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return Double.toString(v);
    }

    private int numberStyle(String format) {
        int id = 0;
        if (format != null) {
            Integer known = formats.get(format);
            if (known == null) {
                known = 164 + formats.size();
                formats.put(format, known);
            }
            id = known;
        }
        for (int i = 0; i < styles.size(); i++) {
            if (styles.get(i)[0] == id && styles.get(i)[1] == 3) {
                return i;
            }
        }
        styles.add(new int[] {id, 3});
        return styles.size() - 1;
    }

    static String col(int index) {
        StringBuilder sb = new StringBuilder();
        int n = index + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            sb.insert(0, (char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return sb.toString();
    }

    private String stylesXml() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        if (!formats.isEmpty()) {
            sb.append("<numFmts count=\"").append(formats.size()).append("\">");
            for (Map.Entry<String, Integer> e : formats.entrySet()) {
                sb.append("<numFmt numFmtId=\"").append(e.getValue()).append("\" formatCode=\"").append(Xml.esc(e.getKey())).append("\"/>");
            }
            sb.append("</numFmts>");
        }
        sb.append("<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font>"
                + "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/><family val=\"2\"/></font></fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF124573\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"").append(styles.size()).append("\">");
        for (int[] st : styles) {
            if (st[1] == 1) {
                sb.append("<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\">"
                        + "<alignment vertical=\"center\" wrapText=\"1\"/></xf>");
            } else if (st[1] == 2) {
                sb.append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">"
                        + "<alignment vertical=\"top\" wrapText=\"1\"/></xf>");
            } else if (st[1] == 3) {
                sb.append("<xf numFmtId=\"").append(st[0]).append("\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" "
                        + "applyAlignment=\"1\"><alignment vertical=\"top\"/></xf>");
            } else {
                sb.append("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>");
            }
        }
        return sb.append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>").toString();
    }
}
