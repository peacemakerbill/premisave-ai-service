package com.premisave.ai.support;

import com.premisave.ai.tools.Mailer;

import java.util.ArrayList;
import java.util.List;

/** Remembers every email instead of sending it. */
public class FakeMailer implements Mailer {

    public final List<Mail> sent = new ArrayList<>();
    public boolean configured = true;
    public Exception failWith;

    @Override
    public boolean configured() {
        return configured;
    }

    @Override
    public String from() {
        return "noreply@premisave.test";
    }

    @Override
    public void send(Mail mail) throws Exception {
        if (failWith != null) {
            throw failWith;
        }
        sent.add(mail);
    }
}
