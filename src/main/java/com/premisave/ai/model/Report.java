package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** A report the agent wrote for someone: markdown, CSV, HTML, JSON or plain text, ready to download. */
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
    public Instant createdAt;
}
