package com.premisave.ai.model;

/** A file the person attached to a message. */
public class AttachmentRef {

    public String id;
    public String name;
    public String contentType;
    public long size;

    public AttachmentRef() {
    }

    public AttachmentRef(String id, String name, String contentType, long size) {
        this.id = id;
        this.name = name;
        this.contentType = contentType;
        this.size = size;
    }
}
