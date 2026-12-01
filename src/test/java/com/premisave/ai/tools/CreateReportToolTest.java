package com.premisave.ai.tools;

import com.premisave.ai.files.ReportFiles;
import com.premisave.ai.model.Report;
import com.premisave.ai.security.Principal;
import com.premisave.ai.support.Fixture;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreateReportToolTest {

    private final Fixture f = new Fixture();

    private ToolContext ctx(Principal p) {
        return new ToolContext(p, "conv-1", "Africa/Nairobi", "approver");
    }

    private String json(String title, String format, String content) {
        return Js.write(Js.object().put("title", title).put("format", format).put("content", content));
    }

    private Report run(String format, String content) {
        CreateReportTool tool = new CreateReportTool(f.library);
        ToolResult r = tool.run(ctx(f.alice), Js.parse(json("Rent roll", format, content)));
        assertFalse(r.error(), r.content());
        JsonNode out = Js.parse(r.content());
        return f.library.report(out.get("reportId").asString()).orElseThrow();
    }

    @Test
    void aPdfIsSavedAsARealFile() {
        Report r = run("pdf", "# Rent roll\n\n| Unit | Rent |\n|---|---|\n| A1 | 100 |\n");
        assertEquals("pdf", r.format);
        assertEquals("rent-roll.pdf", r.filename);
        assertTrue(r.dataBase64 != null && !r.dataBase64.isEmpty());
        assertTrue(r.size > 500);
        byte[] bytes = ReportFiles.bytesOf(r);
        assertEquals(r.size, bytes.length);
        assertEquals("%PDF-", new String(bytes, 0, 5, StandardCharsets.ISO_8859_1));
        assertTrue(r.content.contains("| Unit | Rent |"), "the Markdown it was made from is kept");
    }

    @Test
    void aTextFormatKeepsItsTextAndNoBinary() {
        Report r = run("markdown", "# Hello");
        assertNull(r.dataBase64);
        assertEquals("# Hello", new String(ReportFiles.bytesOf(r), StandardCharsets.UTF_8));
        assertEquals("rent-roll.md", r.filename);
    }

    @Test
    void aWorkbookAndAChartAreSaved() {
        Report x = run("excel", "| a | b |\n|---|---|\n| 1 | 2 |\n");
        assertEquals("xlsx", x.format);
        assertEquals('P', (char) ReportFiles.bytesOf(x)[0], "a zip starts with PK");
        Report c = run("png", "{\"type\":\"pie\",\"x\":[\"a\",\"b\"],\"values\":[1,2]}");
        assertEquals("rent-roll.png", c.filename);
        assertEquals((byte) 0x89, ReportFiles.bytesOf(c)[0]);
    }

    @Test
    void contentThatCannotBecomeThatFileIsRefusedWithAHelpfulReason() {
        CreateReportTool tool = new CreateReportTool(f.library);
        ToolResult bad = tool.run(ctx(f.alice), Js.parse(json("Chart", "png", "this is not a chart")));
        assertTrue(bad.error());
        assertTrue(bad.content().contains("JSON"), bad.content());
        ToolResult unknown = tool.run(ctx(f.alice), Js.parse(json("X", "exe", "x")));
        assertTrue(unknown.error());
        assertTrue(unknown.content().contains("pdf"), unknown.content());
        assertTrue(f.library.reports(f.alice.owner(), 10).isEmpty(), "nothing is saved for a refused file");
    }

    @Test
    void theToolOffersTheNewFormatsAndExplainsContent() {
        CreateReportTool tool = new CreateReportTool(f.library);
        String schema = tool.schema().toString();
        for (String format : new String[] {"pdf", "docx", "xlsx", "csv", "png", "svg"}) {
            assertTrue(schema.contains("\"" + format + "\""), format);
        }
        assertTrue(tool.description().contains("report_ids") && tool.description().contains("Markdown"));
    }

    @Test
    void anEmailCarriesTheRealBinaryFileWithItsType() {
        Report r = run("pdf", "# Rent roll\n\nAll paid.");
        SendEmailTool mail = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        ToolResult sent = mail.run(ctx(f.alice), Js.parse("{\"to\":\"jane@example.com\",\"subject\":\"Rent roll\",\"body\":\"Attached.\",\"report_ids\":\"" + r.id + "\"}"));
        assertFalse(sent.error(), sent.content());
        Mailer.Mail m = f.mailer.sent.get(0);
        assertEquals("rent-roll.pdf", m.attachments().get(0).filename());
        assertEquals("application/pdf", m.attachments().get(0).contentType());
        assertEquals(r.size, m.attachments().get(0).data().length);
        assertEquals("%PDF-", new String(m.attachments().get(0).data(), 0, 5, StandardCharsets.ISO_8859_1));
    }
}
