package com.premisave.ai.tools;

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

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** Saves a report the agent wrote, so the person can open and download it. */
@Component
public class CreateReportTool implements Tool {

    static final int MAX_CHARS = 2_000_000;
    private static final List<String> FORMATS = List.of("markdown", "csv", "html", "json", "text");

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
        return "Save a finished report as a file the person can open and download: markdown for readable reports, csv for tables to open in a spreadsheet, "
                + "html for a formatted page, json for data. Gather and check the numbers first, then write the whole report in content. "
                + "Say in your answer what the report holds, and the system shows the download card.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .string("title", "A short title, for example Rent collected, October 2026.", true)
                .choice("format", "The file format.", FORMATS, true)
                .string("content", "The whole report. For csv, the first line is the header.", true)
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
        String format = Text.lower(Js.str(input, "format"));
        if (title.isEmpty() || content.isBlank()) {
            return ToolResult.fail("title and content are required.");
        }
        if (!FORMATS.contains(format)) {
            return ToolResult.fail("format must be one of " + String.join(", ", FORMATS) + ".");
        }
        if (content.length() > MAX_CHARS) {
            return ToolResult.fail("The report is too long (over " + MAX_CHARS + " characters). Split it.");
        }
        Report r = new Report();
        r.id = Ids.uuid();
        r.userId = ctx.principal().owner();
        r.conversationId = ctx.conversationId();
        r.title = Text.clip(title, 200);
        r.format = format;
        r.filename = fileName(Js.str(input, "filename"), title, format);
        r.content = Redactor.text(content);
        r.createdAt = Instant.now();
        library.save(r);
        ObjectNode out = Js.object();
        out.put("reportId", r.id);
        out.put("title", r.title);
        out.put("format", r.format);
        out.put("filename", r.filename);
        out.put("characters", content.length());
        out.put("downloadUrl", "/api/ai/reports/" + r.id + "/download");
        return ToolResult.ok(Js.write(out));
    }

    static String fileName(String wanted, String title, String format) {
        String base = Text.blank(wanted) ? title : wanted;
        String slug = base.toLowerCase(Locale.ROOT).replaceAll("\\.(md|csv|html|json|txt)$", "").replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            slug = "report";
        }
        return Text.clip(slug, 80) + "." + extension(format);
    }

    public static String extension(String format) {
        return switch (format) {
            case "markdown" -> "md";
            case "csv" -> "csv";
            case "html" -> "html";
            case "json" -> "json";
            default -> "txt";
        };
    }

    public static String contentType(String format) {
        return switch (format) {
            case "markdown" -> "text/markdown; charset=utf-8";
            case "csv" -> "text/csv; charset=utf-8";
            case "html" -> "text/html; charset=utf-8";
            case "json" -> "application/json; charset=utf-8";
            default -> "text/plain; charset=utf-8";
        };
    }
}
