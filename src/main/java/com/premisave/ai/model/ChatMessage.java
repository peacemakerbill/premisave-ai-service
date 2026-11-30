package com.premisave.ai.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One message. The person's message has role user. Each model call of the agent is one message with role assistant: its text and
 * the tool calls it made, with their results. The messages of one run share a turnId, and the app shows them as one answer.
 */
@Document("ai_messages")
public class ChatMessage {

    @Id
    public String id;
    @Indexed
    public String conversationId;
    public String userId;
    public long seq;
    public String turnId;
    public String role;
    public String content = "";
    /** The provider's own thinking, kept only so DeepSeek can be given it back with its tool calls. Never shown. */
    @JsonIgnore
    public String reasoning;
    public List<ToolCallRecord> toolCalls = new ArrayList<>();
    public List<AttachmentRef> attachments = new ArrayList<>();
    public List<Mention> mentions = new ArrayList<>();
    public String provider;
    public String model;
    public int inputTokens;
    public int outputTokens;
    /** UP, DOWN or null. */
    public String feedback;
    /** done, running, error or stopped. */
    public String status = "done";
    public String error;
    public Instant createdAt;
    public Instant updatedAt;
    public Instant editedAt;
}
