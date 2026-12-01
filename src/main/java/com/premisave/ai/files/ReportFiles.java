package com.premisave.ai.files;

import com.premisave.ai.model.Report;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns what the agent wrote into a real file. Documents (pdf, docx), spreadsheets (xlsx, csv), chart images (png, svg) and plain text formats
 * are all made here from the same few inputs, and the same class names, types and reads them back for download and for email.
 */
public final class ReportFiles {

    /** The formats the agent may ask for, in the order it is told about them. */
    public static final List<String> FORMATS = List.of("pdf", "docx", "xlsx", "csv", "png", "svg", "markdown", "text", "json", "html");

    /** The biggest binary file kept with a report. Mongo documents stop at 16 MB and the file is stored as Base64. */
    public static final int MAX_BINARY_BYTES = 6_000_000;

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("md", "markdown"), Map.entry("txt", "text"), Map.entry("excel", "xlsx"), Map.entry("xls", "xlsx"),
            Map.entry("word", "docx"), Map.entry("doc", "docx"), Map.entry("image", "png"), Map.entry("chart", "png"),
            Map.entry("jpg", "png"), Map.entry("jpeg", "png"), Map.entry("htm", "html"), Map.entry("plain", "text"));

    /** A built file, and a note for the agent when something was changed on the way (for instance, a csv that had several tables). */
    public record Built(byte[] bytes, String note) {
    }

    private ReportFiles() {
    }

    /** The format name in its standard spelling, or null when it is not one we make. */
    public static String normalize(String format) {
        String f = format == null ? "" : format.strip().toLowerCase(Locale.ROOT);
        f = ALIASES.getOrDefault(f, f);
        return FORMATS.contains(f) ? f : null;
    }

    public static boolean binary(String format) {
        return "pdf".equals(format) || "docx".equals(format) || "xlsx".equals(format) || "png".equals(format);
    }

    public static boolean image(String format) {
        return "png".equals(format) || "svg".equals(format);
    }

    public static String extension(String format) {
        return switch (format == null ? "" : format) {
            case "markdown" -> "md";
            case "csv" -> "csv";
            case "html" -> "html";
            case "json" -> "json";
            case "pdf" -> "pdf";
            case "docx" -> "docx";
            case "xlsx" -> "xlsx";
            case "png" -> "png";
            case "svg" -> "svg";
            default -> "txt";
        };
    }

    public static String contentType(String format) {
        return switch (format == null ? "" : format) {
            case "markdown" -> "text/markdown; charset=utf-8";
            case "csv" -> "text/csv; charset=utf-8";
            case "html" -> "text/html; charset=utf-8";
            case "json" -> "application/json; charset=utf-8";
            case "pdf" -> "application/pdf";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "png" -> "image/png";
            case "svg" -> "image/svg+xml";
            default -> "text/plain; charset=utf-8";
        };
    }

    /** A short word for what kind of thing the file is, for icons and wording in the apps. */
    public static String kind(String format) {
        return switch (format == null ? "" : format) {
            case "pdf", "docx" -> "document";
            case "xlsx", "csv" -> "sheet";
            case "png", "svg" -> "image";
            default -> "text";
        };
    }

    /**
     * Makes the file. [content] is Markdown for pdf and docx, Markdown tables or CSV for xlsx and csv, and a JSON chart spec for png and svg.
     * Throws IllegalArgumentException with a message the agent can act on when the content cannot be turned into that file.
     */
    public static Built build(String format, String title, String content) {
        String f = normalize(format);
        if (f == null) {
            throw new IllegalArgumentException("format must be one of " + String.join(", ", FORMATS) + ".");
        }
        String name = title == null ? "" : title.strip();
        byte[] out;
        String note = null;
        try {
            switch (f) {
                case "pdf" -> out = PdfWriter.write(name, subtitle(), Md.parse(content));
                case "docx" -> out = DocxWriter.write(name, subtitle(), Md.parse(content));
                case "xlsx" -> out = XlsxWriter.write(name, Tabular.parse(content, name.isEmpty() ? "Data" : name));
                case "csv" -> {
                    List<Tabular.Sheet> sheets = Tabular.parse(content, name.isEmpty() ? "Data" : name);
                    out = Tabular.toCsv(sheets.get(0)).getBytes(StandardCharsets.UTF_8);
                    if (sheets.size() > 1) {
                        note = "A csv file holds one table, so only the first of " + sheets.size() + " was written. Use xlsx for one sheet per table.";
                    }
                }
                case "png" -> out = Charts.png(content);
                case "svg" -> out = Charts.svg(content).getBytes(StandardCharsets.UTF_8);
                default -> out = content.getBytes(StandardCharsets.UTF_8);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (StackOverflowError | OutOfMemoryError e) {
            throw new IllegalArgumentException("The content is too large or too deeply nested to turn into a " + f + " file. Make it smaller or split it.");
        } catch (Throwable e) {
            if ("png".equals(f)) {
                throw new IllegalArgumentException("A png chart could not be drawn on this server. Ask for an svg chart or an xlsx file instead.");
            }
            throw new IllegalArgumentException("The " + f + " file could not be built from that content. Check the structure and try again.");
        }
        if (binary(f) && out.length > MAX_BINARY_BYTES) {
            throw new IllegalArgumentException("The " + f + " file would be over " + (MAX_BINARY_BYTES / 1_000_000) + " MB. Make it shorter or split it.");
        }
        return new Built(out, note);
    }

    /** The file bytes of a stored report: the saved binary file, or the text for the plain formats. */
    public static byte[] bytesOf(Report r) {
        if (r.dataBase64 != null && !r.dataBase64.isEmpty()) {
            return Base64.getDecoder().decode(r.dataBase64);
        }
        return (r.content == null ? "" : r.content).getBytes(StandardCharsets.UTF_8);
    }

    private static String subtitle() {
        return "Premisave · " + LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH));
    }
}
