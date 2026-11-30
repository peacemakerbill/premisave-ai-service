package com.premisave.ai.model;

/**
 * Something the person tagged with @ in a message. kind is SERVICE (focus on that service), PERSON (a Premisave account, with
 * its id and email) or REPORT (a report the agent wrote earlier, whose text is added to the message).
 */
public class Mention {

    public String kind;
    public String id;
    public String label;
    public String email;

    public Mention() {
    }

    public Mention(String kind, String id, String label, String email) {
        this.kind = kind;
        this.id = id;
        this.label = label;
        this.email = email;
    }
}
