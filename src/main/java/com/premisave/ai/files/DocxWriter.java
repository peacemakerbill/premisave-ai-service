package com.premisave.ai.files;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Writes Markdown blocks as a Word document (.docx): real headings, lists, tables and links, so it can be edited afterwards. */
final class DocxWriter {

    private static final int TEXT_WIDTH = 9412;
    private static final Pattern NUMERIC = Pattern.compile("^[-+(]?\\s*([A-Za-z]{3}\\s)?[$€£]?\\s?[-+]?\\d[\\d,.\\s]*%?\\)?$");

    private final StringBuilder body = new StringBuilder();
    private final List<String> links = new ArrayList<>();
    private final List<Integer> numberStarts = new ArrayList<>();

    private DocxWriter() {
    }

    static byte[] write(String title, String subtitle, List<Md.Block> blocks) {
        return new DocxWriter().render(title == null ? "" : title.strip(), subtitle, blocks);
    }

    private byte[] render(String title, String subtitle, List<Md.Block> blocks) {
        if (!title.isEmpty()) {
            body.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/></w:pPr>").append(run(new Md.Run(title, false, false, false, null))).append("</w:p>");
            if (subtitle != null && !subtitle.isBlank()) {
                body.append("<w:p><w:pPr><w:pStyle w:val=\"Subtitle\"/></w:pPr>").append(run(new Md.Run(subtitle, false, false, false, null)))
                        .append("</w:p>");
            }
        }
        int currentNum = 0;
        boolean first = true;
        for (int i = 0; i < blocks.size(); i++) {
            Md.Block b = blocks.get(i);
            Md.Block prev = i > 0 ? blocks.get(i - 1) : null;
            if (first && b instanceof Md.Heading h && h.level() == 1 && Md.plain(h.runs()).strip().equalsIgnoreCase(title)) {
                first = false;
                continue;
            }
            first = false;
            if (b instanceof Md.Heading h) {
                para("Heading" + Math.min(4, Math.max(1, h.level())), "", h.runs());
            } else if (b instanceof Md.Para p) {
                para("BodyText", "", p.runs());
            } else if (b instanceof Md.Item it) {
                int numId = 1;
                if (it.number() > 0) {
                    boolean fresh = !(prev instanceof Md.Item pi) || (pi.number() == 0 && pi.depth() <= it.depth());
                    if (fresh || currentNum == 0) {
                        numberStarts.add(it.number());
                        currentNum = 1 + numberStarts.size();
                    }
                    numId = currentNum;
                }
                para("ListParagraph", "<w:numPr><w:ilvl w:val=\"" + it.depth() + "\"/><w:numId w:val=\"" + numId + "\"/></w:numPr>", it.runs());
            } else if (b instanceof Md.Quote q) {
                para("Quote", "", q.runs());
            } else if (b instanceof Md.Code c) {
                for (String line : c.text().replace("\t", "    ").split("\n", -1)) {
                    para("CodeBlock", "", List.of(new Md.Run(line, false, false, true, null)));
                }
                body.append("<w:p><w:pPr><w:spacing w:after=\"60\"/></w:pPr></w:p>");
            } else if (b instanceof Md.Rule) {
                body.append("<w:p><w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"D1D5DB\"/></w:pBdr>"
                        + "<w:spacing w:before=\"120\" w:after=\"120\"/></w:pPr></w:p>");
            } else if (b instanceof Md.Table t) {
                table(t);
            }
        }
        body.append("<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter\"/><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1247\" w:right=\"1247\" w:bottom=\"1247\" w:left=\"1247\" w:header=\"624\" w:footer=\"624\" w:gutter=\"0\"/></w:sectPr>");
        return pack(title);
    }

    private void para(String style, String extra, List<Md.Run> runs) {
        body.append("<w:p><w:pPr><w:pStyle w:val=\"").append(style).append("\"/>").append(extra).append("</w:pPr>");
        runs(runs);
        body.append("</w:p>");
    }

    private void runs(List<Md.Run> runs) {
        for (Md.Run r : runs) {
            if (r.link() != null) {
                links.add(r.link());
                body.append("<w:hyperlink r:id=\"rIdLink").append(links.size()).append("\" w:history=\"1\">").append(run(r)).append("</w:hyperlink>");
            } else {
                body.append(run(r));
            }
        }
    }

    private static String run(Md.Run r) {
        StringBuilder props = new StringBuilder();
        if (r.link() != null) {
            props.append("<w:rStyle w:val=\"Hyperlink\"/>");
        }
        if (r.code()) {
            props.append("<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>");
        }
        if (r.bold()) {
            props.append("<w:b/>");
        }
        if (r.italic()) {
            props.append("<w:i/>");
        }
        if (r.code()) {
            props.append("<w:sz w:val=\"19\"/><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F3F4F6\"/>");
        }
        return "<w:r>" + (props.length() > 0 ? "<w:rPr>" + props + "</w:rPr>" : "") + "<w:t xml:space=\"preserve\">" + Xml.esc(r.text()) + "</w:t></w:r>";
    }

    private void table(Md.Table t) {
        int n = t.columns();
        if (n == 0) {
            return;
        }
        double[] weight = new double[n];
        boolean[] numeric = new boolean[n];
        for (int c = 0; c < n; c++) {
            weight[c] = Math.max(5, Math.min(36, Md.plain(t.header().get(c)).length() + 2));
            numeric[c] = !t.rows().isEmpty();
        }
        for (List<List<Md.Run>> row : t.rows()) {
            for (int c = 0; c < n; c++) {
                String s = Md.plain(row.get(c)).strip();
                weight[c] = Math.max(weight[c], Math.min(36, s.length() + 2));
                if (!s.isEmpty() && !NUMERIC.matcher(s).matches()) {
                    numeric[c] = false;
                }
            }
        }
        double total = 0;
        for (double w : weight) {
            total += w;
        }
        int[] widths = new int[n];
        for (int c = 0; c < n; c++) {
            widths[c] = (int) Math.round(TEXT_WIDTH * weight[c] / total);
        }
        body.append("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"").append(TEXT_WIDTH).append("\" w:type=\"dxa\"/>"
                + "<w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:top w:w=\"50\" w:type=\"dxa\"/><w:left w:w=\"90\" w:type=\"dxa\"/>"
                + "<w:bottom w:w=\"50\" w:type=\"dxa\"/><w:right w:w=\"90\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>");
        for (int w : widths) {
            body.append("<w:gridCol w:w=\"").append(w).append("\"/>");
        }
        body.append("</w:tblGrid>");
        row(t.header(), widths, numeric, true, false);
        int i = 0;
        for (List<List<Md.Run>> r : t.rows()) {
            row(r, widths, numeric, false, i++ % 2 == 1);
        }
        body.append("</w:tbl><w:p><w:pPr><w:spacing w:after=\"80\"/></w:pPr></w:p>");
    }

    private void row(List<List<Md.Run>> cells, int[] widths, boolean[] numeric, boolean header, boolean zebra) {
        body.append("<w:tr><w:trPr><w:cantSplit/>").append(header ? "<w:tblHeader/>" : "").append("</w:trPr>");
        for (int c = 0; c < widths.length; c++) {
            String fill = header ? "E5EDF5" : (zebra ? "F7F8FA" : null);
            body.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(widths[c]).append("\" w:type=\"dxa\"/>");
            if (fill != null) {
                body.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(fill).append("\"/>");
            }
            body.append("</w:tcPr><w:p><w:pPr><w:pStyle w:val=\"TableText\"/>").append(numeric[c] ? "<w:jc w:val=\"right\"/>" : "").append("</w:pPr>");
            List<Md.Run> runs = c < cells.size() ? cells.get(c) : List.of();
            if (header) {
                List<Md.Run> bold = new ArrayList<>();
                for (Md.Run r : runs) {
                    bold.add(new Md.Run(r.text(), true, r.italic(), r.code(), r.link()));
                }
                runs = bold;
            }
            runs(runs);
            body.append("</w:p></w:tc>");
        }
        body.append("</w:tr>");
    }

    // ---- package ------------------------------------------------------------------------------------------------------------

    private byte[] pack(String title) {
        String now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        StringBuilder rels = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rIdNumbering\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering\" Target=\"numbering.xml\"/>"
                + "<Relationship Id=\"rIdFooter\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>");
        for (int i = 0; i < links.size(); i++) {
            rels.append("<Relationship Id=\"rIdLink").append(i + 1)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" Target=\"")
                    .append(Xml.esc(links.get(i))).append("\" TargetMode=\"External\"/>");
        }
        rels.append("</Relationships>");

        String document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document "
                + "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><w:body>" + body + "</w:body></w:document>";

        return new Xml.Zip()
                .add("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                        + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                        + "<Override PartName=\"/word/numbering.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>"
                        + "<Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>"
                        + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                        + "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>"
                        + "</Types>")
                .add("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                        + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>"
                        + "</Relationships>")
                .add("docProps/core.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                        + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" "
                        + "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><dc:title>" + Xml.esc(title) + "</dc:title>"
                        + "<dc:creator>Premisave</dc:creator><dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                        + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified></cp:coreProperties>")
                .add("docProps/app.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                        + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">"
                        + "<Application>Premisave</Application></Properties>")
                .add("word/document.xml", document)
                .add("word/_rels/document.xml.rels", rels.toString())
                .add("word/styles.xml", styles())
                .add("word/numbering.xml", numbering())
                .add("word/footer1.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:ftr "
                        + "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:p><w:pPr><w:pStyle w:val=\"Footer\"/>"
                        + "<w:jc w:val=\"right\"/></w:pPr><w:r><w:t xml:space=\"preserve\">Page </w:t></w:r>"
                        + "<w:fldSimple w:instr=\" PAGE \"><w:r><w:t>1</w:t></w:r></w:fldSimple><w:r><w:t xml:space=\"preserve\"> of </w:t></w:r>"
                        + "<w:fldSimple w:instr=\" NUMPAGES \"><w:r><w:t>1</w:t></w:r></w:fldSimple></w:p></w:ftr>")
                .finish();
    }

    private static String styles() {
        String ink = "1F2937";
        String brand = "124573";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:styles "
                + "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/>"
                + "<w:color w:val=\"" + ink + "\"/><w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/><w:lang w:val=\"en-GB\"/></w:rPr></w:rPrDefault>"
                + "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"BodyText\"><w:name w:val=\"Body Text\"/><w:basedOn w:val=\"Normal\"/><w:qFormat/></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"BodyText\"/><w:qFormat/>"
                + "<w:pPr><w:spacing w:after=\"60\"/></w:pPr><w:rPr><w:b/><w:color w:val=\"" + brand + "\"/><w:sz w:val=\"48\"/><w:szCs w:val=\"48\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Subtitle\"><w:name w:val=\"Subtitle\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"BodyText\"/><w:qFormat/>"
                + "<w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"12\" w:space=\"6\" w:color=\"" + brand + "\"/></w:pBdr><w:spacing w:after=\"240\"/></w:pPr>"
                + "<w:rPr><w:color w:val=\"6B7280\"/><w:sz w:val=\"20\"/></w:rPr></w:style>"
                + heading(1, 36, 360, 120, brand) + heading(2, 29, 280, 100, brand) + heading(3, 25, 220, 80, ink) + heading(4, 23, 180, 60, ink)
                + "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:spacing w:after=\"40\"/></w:pPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/><w:basedOn w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:pBdr><w:left w:val=\"single\" w:sz=\"18\" w:space=\"8\" w:color=\"9DB8D2\"/></w:pBdr><w:ind w:left=\"284\"/></w:pPr>"
                + "<w:rPr><w:i/><w:color w:val=\"6B7280\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"CodeBlock\"><w:name w:val=\"Code Block\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F3F4F6\"/><w:spacing w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/>"
                + "<w:ind w:left=\"113\" w:right=\"113\"/></w:pPr><w:rPr><w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>"
                + "<w:sz w:val=\"18\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"TableText\"><w:name w:val=\"Table Text\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"0\" w:line=\"250\" w:lineRule=\"auto\"/></w:pPr><w:rPr><w:sz w:val=\"20\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Footer\"><w:name w:val=\"footer\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"0\"/></w:pPr><w:rPr><w:color w:val=\"6B7280\"/><w:sz w:val=\"16\"/></w:rPr></w:style>"
                + "<w:style w:type=\"character\" w:styleId=\"Hyperlink\"><w:name w:val=\"Hyperlink\"/><w:rPr><w:color w:val=\"0D55BD\"/><w:u w:val=\"single\"/></w:rPr></w:style>"
                + "<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"TableNormal\"><w:name w:val=\"Normal Table\"/><w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/>"
                + "<w:tblCellMar><w:top w:w=\"0\" w:type=\"dxa\"/><w:left w:w=\"108\" w:type=\"dxa\"/><w:bottom w:w=\"0\" w:type=\"dxa\"/>"
                + "<w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>"
                + "<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/><w:basedOn w:val=\"TableNormal\"/>"
                + "<w:tblPr><w:tblBorders><w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/><w:left w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/>"
                + "<w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/><w:right w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/>"
                + "<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/><w:insideV w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"D1D5DB\"/>"
                + "</w:tblBorders></w:tblPr></w:style></w:styles>";
    }

    private static String heading(int level, int size, int before, int after, String color) {
        return "<w:style w:type=\"paragraph\" w:styleId=\"Heading" + level + "\"><w:name w:val=\"heading " + level + "\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"BodyText\"/><w:qFormat/><w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before=\"" + before + "\" w:after=\"" + after
                + "\"/><w:outlineLvl w:val=\"" + (level - 1) + "\"/></w:pPr><w:rPr><w:b/><w:color w:val=\"" + color + "\"/><w:sz w:val=\"" + size
                + "\"/><w:szCs w:val=\"" + size + "\"/></w:rPr></w:style>";
    }

    private String numbering() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:numbering "
                + "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">");
        sb.append("<w:abstractNum w:abstractNumId=\"0\"><w:multiLevelType w:val=\"hybridMultilevel\"/>");
        String[] bullets = {"•", "–", "•", "–"};
        for (int l = 0; l < 4; l++) {
            sb.append("<w:lvl w:ilvl=\"").append(l).append("\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"").append(bullets[l])
                    .append("\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"").append(397 + 397 * l).append("\" w:hanging=\"284\"/></w:pPr></w:lvl>");
        }
        sb.append("</w:abstractNum><w:abstractNum w:abstractNumId=\"1\"><w:multiLevelType w:val=\"hybridMultilevel\"/>");
        String[] formats = {"decimal", "lowerLetter", "lowerRoman", "decimal"};
        for (int l = 0; l < 4; l++) {
            sb.append("<w:lvl w:ilvl=\"").append(l).append("\"><w:start w:val=\"1\"/><w:numFmt w:val=\"").append(formats[l]).append("\"/><w:lvlText w:val=\"%")
                    .append(l + 1).append(".\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"").append(454 + 397 * l).append("\" w:hanging=\"340\"/></w:pPr></w:lvl>");
        }
        sb.append("</w:abstractNum><w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>");
        for (int i = 0; i < numberStarts.size(); i++) {
            sb.append("<w:num w:numId=\"").append(i + 2).append("\"><w:abstractNumId w:val=\"1\"/><w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"")
                    .append(numberStarts.get(i)).append("\"/></w:lvlOverride></w:num>");
        }
        return sb.append("</w:numbering>").toString();
    }
}
