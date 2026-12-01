package com.premisave.ai.tools;

import com.premisave.ai.mail.Attachment;

import java.util.List;

/** Sends one email. The real one is SmtpMailer. */
public interface Mailer {

    /** An email with an HTML half, a plain text half and any attached files. */
    record Mail(String replyTo, List<String> to, String subject, String html, String text, List<Attachment> attachments) {
    }

    /** False when no mail server login is set, so nothing can be sent. */
    boolean configured();

    String from();

    void send(Mail mail) throws Exception;
}
