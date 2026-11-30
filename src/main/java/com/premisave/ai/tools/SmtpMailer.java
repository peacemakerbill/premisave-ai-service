package com.premisave.ai.tools;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Sends through the mail server in MAIL_HOST, MAIL_USERNAME and MAIL_PASSWORD, the same way the other services do. */
@Component
public class SmtpMailer implements Mailer {

    private final Optional<JavaMailSender> sender;
    private final String username;

    @Autowired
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
    public void send(String replyTo, List<String> to, String subject, String body, boolean html) throws Exception {
        MimeMessage message = sender.orElseThrow(() -> new IllegalStateException("No mail server is set.")).createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        helper.setFrom(username);
        if (replyTo != null && !replyTo.isBlank()) {
            helper.setReplyTo(replyTo);
        }
        helper.setTo(to.toArray(new String[0]));
        helper.setSubject(subject);
        helper.setText(body, html);
        sender.get().send(message);
    }
}
