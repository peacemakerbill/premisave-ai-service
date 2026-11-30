package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** A file uploaded for the agent to read. Text files keep their text, pictures keep their bytes as Base64. */
@Document("ai_attachments")
public class Attachment {

    @Id
    public String id;
    @Indexed
    public String userId;
    public String name;
    public String contentType;
    public long size;
    /** The text of a text file, cut at 200000 characters. */
    public String text;
    /** The bytes of a picture, as Base64. */
    public String dataBase64;
    public Instant createdAt;

    public boolean isImage() {
        return contentType != null && contentType.startsWith("image/");
    }
}
