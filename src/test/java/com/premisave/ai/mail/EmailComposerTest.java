package com.premisave.ai.mail;

import com.premisave.ai.mail.EmailTemplates.Rendered;
import com.premisave.ai.mail.EmailTemplates.Row;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailComposerTest {

    private final EmailComposer composer = new EmailComposer(new EmailTemplates("help@premisave.test"));

    @Test
    void anAgentEmailNamesTheSenderAndSaysItWasSentWithPremisaveAi() {
        Rendered r = composer.message("alice.mwangi@example.com", "Rent due", "Hi Joe,\n\nPlease pay by Friday.", false, List.of());
        assertTrue(r.html().contains("Alice Mwangi") && r.html().contains(">A</span>") && r.html().contains("Sent with Premisave AI"), r.html());
        assertTrue(r.html().contains("Rent due") && r.html().contains("Please pay by Friday.") && r.html().contains("alice.mwangi@example.com"), r.html());
        assertTrue(r.html().contains("approved it before it was sent"), r.html());
        assertTrue(r.text().contains("From Alice Mwangi, sent with Premisave AI") && r.text().contains("Please pay by Friday.") && r.text().contains("Reply to this email"), r.text());
        assertFalse(r.html().contains(">Report<"), "a plain message is not a report email");
    }

    @Test
    void whatTheModelWritesCanNeverBecomeMarkupOrAnotherSender() {
        Rendered r = composer.message("alice@example.com", "<script>alert(1)</script> Hello", "<script>alert(2)</script><b>x</b>", false, List.of());
        assertFalse(r.html().contains("<script>"), r.html());
        assertTrue(r.html().contains("&lt;script&gt;alert(1)&lt;/script&gt; Hello") && r.html().contains("&lt;b&gt;x&lt;/b&gt;"), r.html());
        Rendered h = composer.message("alice@example.com", "Hi", "<p>ok</p><script>alert(3)</script><a href=\"javascript:alert(4)\">go</a>", true, List.of());
        assertFalse(h.html().contains("alert(3)") || h.html().contains("javascript:"), h.html());
        assertTrue(h.html().contains("ok"));
        assertFalse(h.text().contains("<p>") || h.text().contains("alert(3)"), h.text());
    }

    @Test
    void attachedFilesTurnTheEmailIntoAReportEmail() {
        Attachment csv = new Attachment("rent <roll>.csv", "text/csv", new byte[2048]);
        Rendered r = composer.message("alice@example.com", "Rent roll", "Attached.", false, List.of(csv));
        assertTrue(r.html().contains(">Report<") && r.html().contains("rent &lt;roll&gt;.csv") && r.html().contains("2.0 KB") && r.html().contains(">CSV<"), r.html());
        assertFalse(r.html().contains("rent <roll>"), r.html());
        assertTrue(r.text().contains("Attached:\n- rent <roll>.csv (2.0 KB)") && r.text().startsWith("PREMISAVE AI"), r.text());
        assertTrue(r.html().contains("1 file"));
    }

    @Test
    void aReceiptListsThePlainFactsAndNothingTechnical() {
        Rendered r = composer.receipt("alice@example.com", "Premisave AI moved money for you", "Move money", ZoneId.of("Africa/Nairobi"),
                List.of(new Row("Amount", "500"), new Row("Currency", "KES")), "alice@example.com");
        assertTrue(r.html().contains("moved money for you") && r.html().contains("Amount") && r.html().contains("500") && r.html().contains("Was this not you?"), r.html());
        assertTrue(r.text().contains("What: Move money") && r.text().contains("Approved by: alice@example.com") && r.text().contains("Amount: 500"), r.text());
        assertTrue(r.text().matches("(?s).*When: \\w{3} \\d{1,2} \\w{3} \\d{4}, \\d{2}:\\d{2}.*"), r.text());
    }

    @Test
    void theTestEmailSaysWhoSentItToWhom() {
        Rendered r = composer.test("admin@example.com", "noreply@premisave.test");
        assertTrue(r.html().contains("Premisave AI can send email") && r.html().contains("noreply@premisave.test") && r.html().contains("admin@example.com"), r.html());
    }

    @Test
    void namesAndSizesAreReadable() {
        assertEquals("Alice Mwangi", EmailComposer.nameOf("alice.mwangi@example.com"));
        assertEquals("Joe Otieno", EmailComposer.nameOf("joe_otieno+rent@x.co"));
        assertEquals("Bill", EmailComposer.nameOf("bill92@x.co"));
        assertEquals("Someone at Premisave", EmailComposer.nameOf(""));
        assertEquals("A", EmailComposer.initial("Alice"));
        assertEquals("P", EmailComposer.initial("---"));
        assertEquals("512 B", EmailComposer.size(512));
        assertEquals("1.5 KB", EmailComposer.size(1536));
        assertEquals("2.0 MB", EmailComposer.size(2 * 1024 * 1024));
        assertTrue(EmailComposer.preheader("x".repeat(300), "f").length() <= 110);
        assertEquals("fallback", EmailComposer.preheader("  ", "fallback"));
    }
}
