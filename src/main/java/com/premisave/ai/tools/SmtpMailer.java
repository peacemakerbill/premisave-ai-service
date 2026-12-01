package com.premisave.ai.tools;

import com.premisave.ai.mail.Attachment;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Sends through the mail server in MAIL_HOST, MAIL_USERNAME and MAIL_PASSWORD, the same way the other services do. */
@Component
public class SmtpMailer implements Mailer {

    private final Optional<JavaMailSender> sender;
    private final String username;

    SmtpMailer(Optional<JavaMailSender> sender, @Value("${spring.mail.username:}") String username) {
        this.sender = sender;
        this.username = username == null ? "" : username.trim();
    }

    @Override
    public boolean configured() {
        return sender.isPresent() && !username.isEmpty();
    }

    @Override
    public String from() {
        return username;
    }

    @Override
    public void send(Mail mail) throws Exception {
        MimeMessage message = sender.orElseThrow(() -> new IllegalStateException("No mail server is set.")).createMimeMessage();
        // Plain text and HTML together, so a mail app picks the one it can show, and files travel beside them.
        MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, "UTF-8");
        helper.setFrom(username);
        if (mail.replyTo() != null && !mail.replyTo().isBlank()) {
            helper.setReplyTo(mail.replyTo());
        }
        helper.setTo(mail.to().toArray(new String[0]));
        helper.setSubject(mail.subject());
        helper.setText(mail.text(), mail.html());
        if (mail.attachments() != null) {
            for (Attachment a : mail.attachments()) {
                helper.addAttachment(a.filename(), new ByteArrayResource(a.data()), a.contentType());
            }
        }
        sender.get().send(message);
    }
}
