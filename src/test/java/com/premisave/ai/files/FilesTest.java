package com.premisave.ai.files;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilesTest {

    private static final String REPORT = "# Rent roll\n\nSome **bold** text and a [link](https://premisave.com/help).\n\n- one\n  - nested\n- two\n\n1. first\n2. second\n\n"
            + "| Unit | Rent |\n|---|---:|\n| A1 | 1,000 |\n| A2 | 2,500.50 |\n\n> quoted\n\n```\ncode here\n```\n";

    private static Map<String, String> unzip(byte[] zip) throws Exception {
        Map<String, String> out = new TreeMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                out.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    /** Every content stream of a PDF, inflated, with text shown as the hex the writer used. */
    private static String pdfStreams(byte[] pdf) throws Exception {
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (true) {
            int a = s.indexOf("stream\n", from);
            if (a < 0) {
                break;
            }
            int b = s.indexOf("\nendstream", a);
            Inflater inf = new Inflater();
            inf.setInput(pdf, a + 7, b - a - 7);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    break;
                }
                bo.write(buf, 0, n);
            }
            out.append(bo.toString(StandardCharsets.ISO_8859_1));
            from = b + 10;
        }
        return out.toString();
    }

    private static String hex(String text) {
        return HexFormat.of().formatHex(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void markdownIsCutIntoBlocksAndInlineStyles() {
        List<Md.Block> blocks = Md.parse(REPORT);
        assertTrue(blocks.get(0) instanceof Md.Heading h && h.level() == 1);
        Md.Para p = (Md.Para) blocks.get(1);
        assertTrue(p.runs().stream().anyMatch(r -> r.bold() && r.text().equals("bold")));
        assertTrue(p.runs().stream().anyMatch(r -> "https://premisave.com/help".equals(r.link()) && r.text().equals("link")));
        assertEquals(2, blocks.stream().filter(b -> b instanceof Md.Item i && i.number() > 0).count());
        assertTrue(blocks.stream().anyMatch(b -> b instanceof Md.Item i && i.depth() == 1));
        Md.Table t = (Md.Table) blocks.stream().filter(b -> b instanceof Md.Table).findFirst().orElseThrow();
        assertEquals(2, t.columns());
        assertEquals(2, t.rows().size());
        assertTrue(blocks.stream().anyMatch(b -> b instanceof Md.Code c && c.text().equals("code here")));
        assertTrue(blocks.stream().anyMatch(b -> b instanceof Md.Quote));
    }

    @Test
    void snakeCaseAndStarsInMathAreNotEmphasis() {
        Md.Para p = (Md.Para) Md.parse("snake_case_name and 3 * 4 = 12").get(0);
        assertEquals(1, p.runs().size());
        assertEquals("snake_case_name and 3 * 4 = 12", p.runs().get(0).text());
    }

    @Test
    void onlyHttpAndMailLinksAreKept() {
        Md.Para p = (Md.Para) Md.parse("[x](javascript:alert(1)) and [y](https://ok.example/a)").get(0);
        assertTrue(p.runs().stream().noneMatch(r -> r.link() != null && r.link().startsWith("javascript")));
        assertTrue(p.runs().stream().anyMatch(r -> "https://ok.example/a".equals(r.link())));
    }

    @Test
    void aPdfHasPagesTextAndLinks() throws Exception {
        byte[] pdf = ReportFiles.build("pdf", "Rent roll", REPORT).bytes();
        String head = new String(pdf, 0, 8, StandardCharsets.ISO_8859_1);
        assertTrue(head.startsWith("%PDF-1."), head);
        assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).trim().endsWith("%%EOF"));
        String body = pdfStreams(pdf);
        assertTrue(body.contains(hex("Rent")), "text is drawn");
        assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).contains("/URI (https://premisave.com/help)"));
        assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).contains("/Count 1"));
    }

    @Test
    void aLongTableRunsOntoMorePagesAndRepeatsItsHeader() throws Exception {
        StringBuilder md = new StringBuilder("| Unit | Rent |\n|---|---|\n");
        for (int i = 0; i < 120; i++) {
            md.append("| A").append(i).append(" | ").append(i * 10).append(" |\n");
        }
        byte[] pdf = ReportFiles.build("pdf", "Long", md.toString()).bytes();
        String all = new String(pdf, StandardCharsets.ISO_8859_1);
        assertFalse(all.contains("/Count 1 "), "more than one page");
        assertTrue(pdfStreams(pdf).split(hex("Unit"), -1).length - 1 >= 2, "the header comes back on the next page");
    }

    @Test
    void textOutsideWesternEuropeShowsAsAQuestionMarkAndNeverBreaksTheFile() throws Exception {
        byte[] pdf = ReportFiles.build("pdf", "T", "Habari 中文 ☃ café €").bytes();
        String body = pdfStreams(pdf);
        assertTrue(body.contains("<" + hex("Habari") + ">"), "ordinary words are drawn");
        assertTrue(body.contains("<3f3f>"), "two Chinese characters become two question marks");
        assertTrue(body.contains("<636166e9>") && body.contains("<80>"), "accents and the euro sign stay");
    }

    @Test
    void aWordDocumentHasHeadingsListsTablesAndLinks() throws Exception {
        Map<String, String> z = unzip(ReportFiles.build("docx", "Rent roll", REPORT).bytes());
        assertTrue(z.containsKey("[Content_Types].xml") && z.containsKey("word/document.xml") && z.containsKey("word/styles.xml"));
        String doc = z.get("word/document.xml");
        assertTrue(doc.contains("<w:tbl>") && doc.contains("w:tblHeader") && doc.contains("Heading") || doc.contains("Title"));
        assertTrue(doc.contains("<w:hyperlink"));
        assertTrue(z.get("word/_rels/document.xml.rels").contains("https://premisave.com/help"));
        assertTrue(z.get("word/numbering.xml").contains("w:numId=\"2\""));
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(doc.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void controlCharactersNeverBreakTheXml() throws Exception {
        Map<String, String> z = unzip(ReportFiles.build("docx", "T\u0001", "bad \u0000 char & <tag> \u0008 here").bytes());
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(z.get("word/document.xml").getBytes(StandardCharsets.UTF_8)));
        assertTrue(z.get("word/document.xml").contains("&amp;") && z.get("word/document.xml").contains("&lt;tag&gt;"));
    }

    @Test
    void aWorkbookKeepsNumbersAsNumbersAndOnlySafeFormulas() throws Exception {
        String md = "## Rent\n\n| Unit | Rent | Paid | Phone | Note |\n|---|---|---|---|---|\n"
                + "| A1 | KES 1,000 | 2026-11-03 | 0712345678 | =SUM(B2:B3) |\n"
                + "| A2 | 2,500.50 | 12.5% | +254712345678 | =HYPERLINK(\"http://evil\") |\n\n## Second\n\n| a |\n|---|\n| 1 |\n";
        Map<String, String> z = unzip(ReportFiles.build("xlsx", "Book", md).bytes());
        assertTrue(z.containsKey("xl/worksheets/sheet1.xml") && z.containsKey("xl/worksheets/sheet2.xml"));
        assertTrue(z.get("xl/workbook.xml").contains("name=\"Rent\"") && z.get("xl/workbook.xml").contains("name=\"Second\""));
        String sheet = z.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("<f>SUM(B2:B3)</f>"), sheet);
        assertFalse(sheet.contains("HYPERLINK") && sheet.contains("<f>HYPERLINK"), "unsafe formulas stay text");
        assertTrue(z.get("xl/sharedStrings.xml").contains("=HYPERLINK("), "the text is kept, as text");
        assertTrue(sheet.contains("<v>1000</v>") && sheet.contains("<v>2500.5</v>") && sheet.contains("<v>0.125</v>"));
        assertTrue(z.get("xl/sharedStrings.xml").contains(">0712345678<") && z.get("xl/sharedStrings.xml").contains(">+254712345678<"), "phone numbers stay text");
        assertTrue(z.get("xl/styles.xml").contains("KES"), "the currency shows in the cell");
        assertTrue(z.get("xl/workbook.xml").contains("fullCalcOnLoad=\"1\""));
    }

    @Test
    void formulasThatCouldReachOutsideTheSheetAreRefused() {
        assertTrue(XlsxWriter.safeFormula("SUM(A1:A3)"));
        assertTrue(XlsxWriter.safeFormula("ROUND(B2/B3*100, 1)"));
        assertTrue(XlsxWriter.safeFormula("IF(A1>0, 1, 0)"));
        assertFalse(XlsxWriter.safeFormula("HYPERLINK(\"http://x\")"));
        assertFalse(XlsxWriter.safeFormula("WEBSERVICE(A1)"));
        assertFalse(XlsxWriter.safeFormula("INDIRECT(A1)"));
        assertFalse(XlsxWriter.safeFormula("A1+Sheet2!B1"));
        assertFalse(XlsxWriter.safeFormula("cmd|' /C calc'!A0"));
        assertFalse(XlsxWriter.safeFormula("SUM(A1:A3"));
        assertFalse(XlsxWriter.safeFormula("SUM(A1:A3))"));
        assertFalse(XlsxWriter.safeFormula(""));
    }

    @Test
    void leadingZerosAndLongNumbersStayText() {
        assertTrue(XlsxWriter.classify("00123").toString().startsWith("Text"));
        assertTrue(XlsxWriter.classify("254712345678").toString().startsWith("Text"));
        assertTrue(XlsxWriter.classify("2026-02-30").toString().startsWith("Text"), "not a real date");
        assertTrue(XlsxWriter.classify("42").toString().startsWith("Num"));
        assertTrue(XlsxWriter.classify("").toString().startsWith("Blank"));
    }

    @Test
    void csvIsCleanedAndCannotRunAsAFormula() {
        ReportFiles.Built b = ReportFiles.build("csv", "T", "| Name | Note |\n|---|---|\n| A | =cmd() |\n| B | -5 |\n| C | @x |\n| D | -text |\n");
        String csv = new String(b.bytes(), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("﻿Name,Note\r\n"), csv);
        assertTrue(csv.contains("A,'=cmd()") && csv.contains("B,-5\r\n") && csv.contains("C,'@x") && csv.contains("D,'-text"), csv);
    }

    @Test
    void csvTextIsReadWhateverTheSeparator() {
        List<List<String>> rows = Tabular.csv("name;qty\nbolt;5\n\"nut; big\";7\n");
        assertEquals(List.of("nut; big", "7"), rows.get(2));
        assertNull(Tabular.csv("just one line"));
        ReportFiles.Built b = ReportFiles.build("csv", "T", "## A\n\n| x |\n|---|\n| 1 |\n\n## B\n\n| y |\n|---|\n| 2 |\n");
        assertNotNull(b.note(), "the agent is told only the first table was written");
    }

    @Test
    void sheetNamesAreValidForExcel() {
        java.util.Set<String> used = new java.util.HashSet<>();
        assertEquals("Q1 Rent", Tabular.sheetName("Q1/Rent", used));
        assertEquals("q1 rent 2", Tabular.sheetName("q1 rent", used));
        assertEquals(31, Tabular.sheetName("x".repeat(80), used).length());
        assertEquals("Sheet", Tabular.sheetName("   ", used));
    }

    @Test
    void aChartIsDrawnAsPngAndAsSvg() throws Exception {
        String spec = "{\"type\":\"bar\",\"title\":\"Rent\",\"unit\":\"KES\",\"x\":[\"Jan\",\"Feb\"],\"series\":[{\"name\":\"Rent\",\"values\":[120,150]}]}";
        byte[] png = ReportFiles.build("png", "Rent", spec).bytes();
        assertEquals((byte) 0x89, png[0]);
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(1800, img.getWidth());
        assertEquals(1040, img.getHeight());
        String svg = new String(ReportFiles.build("svg", "Rent", spec).bytes(), StandardCharsets.UTF_8);
        assertTrue(svg.contains("<svg") && svg.contains("Rent"));
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void everyChartTypeDraws() {
        String x = "\"x\":[\"a\",\"b\",\"c\"]";
        String two = "\"series\":[{\"name\":\"s1\",\"values\":[1,2,3]},{\"name\":\"s2\",\"values\":[3,-2,1]}]";
        for (String type : new String[] {"bar", "line", "area"}) {
            assertTrue(Charts.svg("{\"type\":\"" + type + "\"," + x + "," + two + "}").contains("<svg"), type);
            assertTrue(Charts.svg("{\"type\":\"" + type + "\",\"stacked\":true," + x + "," + two + "}").contains("<svg"), type + " stacked");
        }
        assertTrue(Charts.svg("{\"type\":\"hbar\"," + x + "," + two + "}").contains("<svg"));
        assertTrue(Charts.svg("{\"type\":\"pie\"," + x + ",\"values\":[1,2,3]}").contains("<path"));
        assertTrue(Charts.svg("{\"type\":\"donut\"," + x + ",\"values\":[0,0,5]}").contains("Total"));
        assertTrue(Charts.svg("{\"type\":\"pie\",\"x\":[\"only\"],\"values\":[7]}").contains("<path"), "one full slice");
        assertTrue(Charts.svg("{\"type\":\"line\",\"x\":[\"a\"],\"series\":[[5]]}").contains("<circle"), "a single point still shows");
    }

    @Test
    void aBadChartSpecSaysWhatIsWrong() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Charts.svg("{not json")).getMessage().contains("not valid JSON"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Charts.svg("{\"type\":\"radar\",\"x\":[\"a\"],\"series\":[[1]]}")).getMessage().contains("radar"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> Charts.svg("{\"x\":[\"a\",\"b\"],\"series\":[{\"name\":\"s\",\"values\":[1]}]}")).getMessage().contains("must match"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Charts.svg("{\"type\":\"pie\",\"x\":[\"a\"],\"values\":[-1]}")).getMessage().contains("negative"));
        StringBuilder many = new StringBuilder("{\"x\":[\"a\"],\"series\":[");
        for (int i = 0; i < 9; i++) {
            many.append(i > 0 ? "," : "").append("[1]");
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Charts.svg(many + "]}")).getMessage().contains("at most 8"));
    }

    @Test
    void chartTextCannotInjectMarkup() {
        String svg = Charts.svg("{\"type\":\"bar\",\"title\":\"</text><script>alert(1)</script>\",\"x\":[\"<b>\"],\"series\":[[1]]}");
        assertFalse(svg.contains("<script>"));
        assertTrue(svg.contains("&lt;script&gt;"));
    }

    @Test
    void unknownFormatsAndAliases() {
        assertEquals("xlsx", ReportFiles.normalize("Excel"));
        assertEquals("markdown", ReportFiles.normalize("md"));
        assertEquals("text", ReportFiles.normalize("TXT"));
        assertNull(ReportFiles.normalize("exe"));
        assertThrows(IllegalArgumentException.class, () -> ReportFiles.build("exe", "t", "c"));
        assertEquals("application/pdf", ReportFiles.contentType("pdf"));
        assertEquals("image", ReportFiles.kind("png"));
    }

    @Test
    void sameInputGivesTheSameWorkbookStructureEveryTime() throws Exception {
        String md = "| a | b |\n|---|---|\n| 1 | x |\n";
        assertEquals(unzip(ReportFiles.build("xlsx", "T", md).bytes()), unzip(ReportFiles.build("xlsx", "T", md).bytes()));
    }
}
