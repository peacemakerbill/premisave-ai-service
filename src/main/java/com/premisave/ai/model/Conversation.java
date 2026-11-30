package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.index.Indexed;

import java.time.Instant;

/**
 * One chat with the agent. A conversation belongs to one person. runState says what the agent is doing in it: IDLE, RUNNING,
 * WAITING_APPROVAL (it asked to do something and is waiting for the person) or ERROR.
 */
@Document("ai_conversations")
public class Conversation {

    public static final String IDLE = "IDLE";
    public static final String RUNNING = "RUNNING";
    public static final String WAITING = "WAITING_APPROVAL";
    public static final String ERROR = "ERROR";

    @Id
    public String id;
    @Indexed
    public String userId;
    public String title;
    public boolean titleAuto = true;
    public boolean pinned;
    public boolean archived;
    public String preview;
    public String runState = IDLE;
    public String runError;
    public Instant runStartedAt;
    public boolean cancelRequested;
    /** Counts every message ever added, so messages keep their order even after some are removed. */
    public long seqCounter;
    public String lastProvider;
    public String lastModel;
    public Instant createdAt;
    @Indexed
    public Instant updatedAt;
}
