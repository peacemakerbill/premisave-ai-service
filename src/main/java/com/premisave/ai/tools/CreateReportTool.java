package com.premisave.ai.tools;

import com.premisave.ai.files.ReportFiles;
import com.premisave.ai.model.Report;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** Saves a report the agent wrote, so the person can open and download it. */
@Component
public class CreateReportTool implements Tool {

    static final int MAX_CHARS = 2_000_000;
    private static final List<String> FORMATS = ReportFiles.FORMATS;

    private final LibraryStore library;

    public CreateReportTool(LibraryStore library) {
        this.library = library;
    }

    @Override
    public String name() {
        return "create_report";
    }

    @Override
    public String description() {
        return "Make a real file the person can open, download and attach to an email: a PDF, a Word document, an Excel workbook, a CSV, a chart image or a "
                + "text file. Pick the format that fits: pdf for a report to read or share (the default for a written report), docx when they want to edit it, "
                + "xlsx for figures and tables to work with, csv for a plain data export, png for a chart (svg only when asked), and markdown, text, json or html "
                + "only when they ask for those. Gather and check the numbers first, then write the whole thing in content. "
                + "content by format: pdf and docx take Markdown (# headings, - lists, **bold**, [links](https://...), | tables |, > quotes, ``` code); "
                + "xlsx takes Markdown tables, one per sheet, with the heading above a table naming the sheet, plain numbers (1240000, 12.5%, 2026-11-03) and "
                + "formulas such as =SUM(B2:B9); csv takes a header line then rows; png and svg take a JSON chart spec: "
                + "{\"type\":\"bar|line|area|pie|donut\",\"title\":\"...\",\"unit\":\"KES\",\"x\":[\"Jan\",\"Feb\"],"
                + "\"series\":[{\"name\":\"Rent\",\"values\":[120,150]}]} (add \"stacked\":true or \"horizontal\":true for bars; a pie takes \"x\" and \"values\"). "
                + "Text in PDFs supports Western European characters only. To email a file, pass the reportId this returns to send_email as report_ids. "
                + "Say in your answer what the file holds, and the system shows the download card.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .string("title", "A short title, for example Rent collected, October 2026.", true)
                .choice("format", "The file format.", FORMATS, true)
                .string("content", "The whole content, in the form the format takes (see the tool description).", true)
                .string("filename", "File name without extension. Optional.", false)
                .build();
    }

    @Override
    public boolean enabled(SettingsService s) {
        return s.flag(SettingsCatalog.TOOL_REPORTS);
    }

    @Override
    public Risk risk(JsonNode input) {
        return Risk.SAFE;
    }

    @Override
    public String summary(JsonNode input) {
        return "Create the report \"" + Text.clip(Js.str(input, "title"), 120) + "\"";
    }

    @Override
    public ToolResult run(ToolContext ctx, JsonNode input) {
        String title = Js.str(input, "title").trim();
        String content = Js.str(input, "content");
        String format = ReportFiles.normalize(Js.str(input, "format"));
        if (title.isEmpty() || content.isBlank()) {
            return ToolResult.fail("title and content are required.");
        }
        if (format == null) {
            return ToolResult.fail("format must be one of " + String.join(", ", FORMATS) + ".");
        }
        if (content.length() > MAX_CHARS) {
            return ToolResult.fail("The report is too long (over " + MAX_CHARS + " characters). Split it.");
        }
        String safe = Redactor.text(content);
        ReportFiles.Built built;
        try {
            built = ReportFiles.build(format, title, safe);
        } catch (IllegalArgumentException e) {
            return ToolResult.fail(e.getMessage());
        }
        Report r = new Report();
        r.id = Ids.uuid();
        r.userId = ctx.principal().owner();
        r.conversationId = ctx.conversationId();
        r.title = Text.clip(title, 200);
        r.format = format;
        r.filename = fileName(Js.str(input, "filename"), title, format);
        r.size = built.bytes().length;
        if (ReportFiles.binary(format)) {
            r.content = safe;
            r.dataBase64 = Base64.getEncoder().encodeToString(built.bytes());
        } else {
            r.content = new String(built.bytes(), StandardCharsets.UTF_8);
        }
        r.createdAt = Instant.now();
        library.save(r);
        ObjectNode out = Js.object();
        out.put("reportId", r.id);
        out.put("title", r.title);
        out.put("format", r.format);
        out.put("filename", r.filename);
        out.put("bytes", r.size);
        out.put("downloadUrl", "/api/ai/reports/" + r.id + "/download");
        if (built.note() != null) {
            out.put("note", built.note());
        }
        return ToolResult.ok(Js.write(out));
    }

    static String fileName(String wanted, String title, String format) {
        String base = Text.blank(wanted) ? title : wanted;
        String slug = base.toLowerCase(Locale.ROOT).replaceAll("\\.(md|csv|html|json|txt|pdf|docx|xlsx|png|svg)$", "").replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            slug = "report";
        }
        return Text.clip(slug, 80) + "." + extension(format);
    }

    public static String extension(String format) {
        return ReportFiles.extension(format);
    }

    public static String contentType(String format) {
        return ReportFiles.contentType(format);
    }
}
