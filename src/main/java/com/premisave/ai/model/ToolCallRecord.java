package com.premisave.ai.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A tool the agent called inside a message, and what came of it. status is PENDING_APPROVAL, APPROVED (waiting to run), RUNNING, DONE, ERROR or DENIED.
 * [input] and [output] are JSON text and stay on the server: the app is only ever shown [title], [kind], [details] (while the call waits for
 * a yes) and a plain result, so endpoints and payloads are never visible. [summary] is the technical one line kept for the audit log.
 */
public class ToolCallRecord {

    public static final String PENDING = "PENDING_APPROVAL";
    public static final String RUNNING = "RUNNING";
    public static final String DONE = "DONE";
    public static final String ERROR = "ERROR";
    public static final String DENIED = "DENIED";
    public static final String APPROVED = "APPROVED";

    /** One line of what the person is asked to approve: a label and a value, for example Amount and 500. */
    public static class Detail {
        public String label;
        public String value;

        public Detail() {
        }

        public Detail(String label, String value) {
            this.label = label;
            this.value = value;
        }
    }

    public String id;
    public String name;
    /** lookup, change, delete, money, email, report or info. What kind of thing this call is, in the person's terms. */
    public String kind;
    /** What the call does, in plain words. Shown instead of the endpoint. */
    public String title;
    /** The plain facts of a change, shown while it waits for approval. Secrets and technical fields are left out. */
    public List<Detail> details = new ArrayList<>();
    public String input;
    public String status = RUNNING;
    public String output;
    public String summary;
    public String risk;
    public String approvedBy;
    public long durationMs;
    public Instant startedAt;
}
