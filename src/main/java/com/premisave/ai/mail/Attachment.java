package com.premisave.ai.mail;

/** A file that travels with an email. */
public record Attachment(String filename, String contentType, byte[] data) {

    /** CSV, HTML, MD and so on, from the file name. */
    public String kind() {
        int dot = filename == null ? -1 : filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1 ? "FILE" : filename.substring(dot + 1).toUpperCase(java.util.Locale.ROOT);
    }
}
