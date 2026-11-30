package com.premisave.ai.model;

import java.time.Instant;

/**
 * A tool the agent called inside a message, and what came of it. status is PENDING_APPROVAL, APPROVED (waiting to run), RUNNING, DONE, ERROR or DENIED.
 * [input] and [output] are JSON text. [summary] is the one line shown on the approval card.
 */
public class ToolCallRecord {

    public static final String PENDING = "PENDING_APPROVAL";
    public static final String RUNNING = "RUNNING";
    public static final String DONE = "DONE";
    public static final String ERROR = "ERROR";
    public static final String DENIED = "DENIED";
    public static final String APPROVED = "APPROVED";

    public String id;
    public String name;
    public String input;
    public String status = RUNNING;
    public String output;
    public String summary;
    public String risk;
    public String approvedBy;
    public long durationMs;
    public Instant startedAt;
}
