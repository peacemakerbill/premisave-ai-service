package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * A report the agent wrote for someone, ready to download: a PDF, Word or Excel file, a chart image, or markdown, CSV, HTML, JSON or plain text.
 * Plain formats keep their text in [content]. Binary files keep their bytes in [dataBase64] and the Markdown or chart spec they were built from in [content].
 */
@Document("ai_reports")
public class Report {

    @Id
    public String id;
    @Indexed
    public String userId;
    public String conversationId;
    public String title;
    public String format;
    public String filename;
    public String content;
    /** The file itself for pdf, docx, xlsx and png, as Base64. Empty for the text formats. */
    public String dataBase64;
    /** Size of the file in bytes. */
    public long size;
    public Instant createdAt;
}
