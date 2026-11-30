package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** One thing the agent did for someone: a call to a service or an email. Administrators can read the trail. */
@Document("ai_audit")
public class AuditEntry {

    @Id
    public String id;
    @Indexed
    public String userId;
    public String email;
    public String conversationId;
    public String tool;
    public String service;
    public String method;
    public String path;
    public String risk;
    public int status;
    public boolean ok;
    public String approvedBy;
    public String summary;
    public String error;
    public long durationMs;
    @Indexed
    public Instant createdAt;
}
