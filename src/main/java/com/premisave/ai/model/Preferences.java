package com.premisave.ai.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** One person's own settings for their AI, kept on the server so they follow them to every device. */
@Document("ai_preferences")
public class Preferences {

    /** The person: Principal.owner(). */
    @Id
    public String id;
    /** True: Enter sends the message. False: Enter starts a new line and Ctrl or Cmd with Enter sends. */
    public boolean enterToSend = true;
    /** Show the agent's steps open instead of folded. */
    public boolean stepsOpen = false;
    /** The file to make when a report is asked for without a format: auto, pdf, docx, xlsx, csv, markdown or text. */
    public String defaultFile = "auto";
    /** Receipt emails after the agent changes something: follow (what the workspace says), on or off. */
    public String emailReceipts = "follow";
    /** Short notes on how this person likes answers written. */
    public String instructions = "";
    public Instant updatedAt;
}
