package com.premisave.ai.tools;

import java.util.List;

/** Sends one email. The real one is SmtpMailer. */
public interface Mailer {

    /** False when no mail server login is set, so nothing can be sent. */
    boolean configured();

    String from();

    void send(String replyTo, List<String> to, String subject, String body, boolean html) throws Exception;
}
