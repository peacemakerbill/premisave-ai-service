package com.premisave.ai.tools;

import com.premisave.ai.security.Principal;
import com.premisave.ai.support.FakeMailer;
import com.premisave.ai.support.Fixture;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolsTest {

    private final Fixture f = new Fixture();

    private ToolContext ctx(Principal p) {
        return new ToolContext(p, "conv-1", "Africa/Nairobi", "approver");
    }

    @Test
    void emailAlwaysAsksAndCarriesThePersonsReplyAddress() {
        FakeMailer mailer = f.mailer;
        SendEmailTool tool = new SendEmailTool(mailer, f.settings, f.library, f.composer);
        JsonNode in = Js.parse("{\"to\":\"jane@example.com, joe@example.com\",\"subject\":\"Rent\",\"body\":\"Please pay.\"}");
        assertEquals(Risk.EMAIL, tool.risk(in));
        assertNull(tool.refusal(in));
        assertTrue(f.policy.needsApproval(tool.risk(in)));
        assertTrue(tool.summary(in).contains("jane@example.com"));
        ToolResult r = tool.run(ctx(f.alice), in);
        assertFalse(r.error(), r.content());
        assertEquals(1, mailer.sent.size());
        Mailer.Mail mail = mailer.sent.get(0);
        assertEquals("alice@example.com", mail.replyTo());
        assertEquals(List.of("jane@example.com", "joe@example.com"), mail.to());
        assertEquals("Rent", mail.subject());
        assertTrue(mail.html().contains("Please pay.") && mail.html().contains("Sent with Premisave AI") && mail.html().contains("Alice"), mail.html());
        assertTrue(mail.text().contains("Please pay.") && mail.text().contains("alice@example.com"), mail.text());
        assertEquals("EMAIL", f.library.audit.get(0).risk);
        assertEquals("approver", f.library.audit.get(0).approvedBy);
        assertTrue(f.library.audit.get(0).ok);
    }

    @Test
    void emailChecksAddressesAndAllowedDomains() {
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        assertNotNull(tool.refusal(Js.parse("{\"to\":\"not-an-address\",\"subject\":\"s\",\"body\":\"b\"}")));
        assertNotNull(tool.refusal(Js.parse("{\"to\":\"a@b.co\",\"subject\":\"\",\"body\":\"b\"}")));
        assertNotNull(tool.refusal(Js.parse("{\"to\":\"\",\"subject\":\"s\",\"body\":\"b\"}")));
        f.with("ai.email.allowed-domains", "premisave.com");
        String why = tool.refusal(Js.parse("{\"to\":\"x@gmail.com\",\"subject\":\"s\",\"body\":\"b\"}"));
        assertNotNull(why);
        assertTrue(why.contains("gmail.com"));
        assertNull(tool.refusal(Js.parse("{\"to\":\"x@premisave.com\",\"subject\":\"s\",\"body\":\"b\"}")));
    }

    @Test
    void emailWithoutAMailServerSaysSo() {
        FakeMailer mailer = f.mailer;
        mailer.configured = false;
        ToolResult r = new SendEmailTool(mailer, f.settings, f.library, f.composer).run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"body\":\"b\"}"));
        assertTrue(r.error());
        assertTrue(r.content().contains("MAIL_USERNAME"));
        assertEquals(0, mailer.sent.size());
    }

    @Test
    void theDeveloperTokenGoesOnlyToTheDeveloperService() {
        f.http.on("GET", "developer.test/api/v1/me", 200, "{}");
        f.http.on("GET", "wallet.test/wallet/balance", 200, "{}");
        Principal both = f.alice.withDeveloperToken("dev-token");
        f.gateway.call(both, "developer", "GET", "/api/v1/me", null, null);
        f.gateway.call(both, "wallet", "GET", "/wallet/balance", null, null);
        assertEquals("Bearer dev-token", f.http.sent.get(0).headers().get("Authorization"));
        assertEquals("Bearer tok-alice", f.http.sent.get(1).headers().get("Authorization"));
    }

    @Test
    void aDeveloperAccountCannotReachAccountServicesAndAnAccountNeedsADeveloperTokenForTheDeveloperService() {
        Principal dev = new Principal(Principal.Kind.DEVELOPER, "d1", "", "DEVELOPER", "dev-token", null);
        ServiceGateway.GatewayException e = assertThrows(ServiceGateway.GatewayException.class, () -> f.gateway.call(dev, "wallet", "GET", "/wallet/balance", null, null));
        assertTrue(e.getMessage().contains("Premisave account"), e.getMessage());
        assertThrows(ServiceGateway.GatewayException.class, () -> f.gateway.call(f.alice, "developer", "GET", "/api/v1/me", null, null));
        assertEquals(0, f.http.sent.size());
    }

    @Test
    void callApiReportsAnUnreachableServiceInsteadOfThrowing() {
        CallApiTool tool = new CallApiTool(f.catalog, f.gateway, f.policy, f.settings, f.library);
        f.http.failWith(new java.io.IOException("connection refused"));
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"service\":\"wallet\",\"method\":\"GET\",\"path\":\"/wallet/balance\"}"));
        assertTrue(r.error());
        assertTrue(r.content().contains("not available right now"), r.content());
        assertFalse(r.content().contains("connection refused") || r.content().contains("localhost") || r.content().contains("8084"), r.content());
    }

    @Test
    void callApiAddsHintsAndCutsHugeAnswers() {
        CallApiTool tool = new CallApiTool(f.catalog, f.gateway, f.policy, f.settings, f.library);
        f.http.on("GET", "wallet.test/wallet/balance", 403, "{\"message\":\"Forbidden\"}");
        ToolResult denied = tool.run(ctx(f.alice), Js.parse("{\"service\":\"wallet\",\"method\":\"GET\",\"path\":\"/wallet/balance\"}"));
        assertFalse(denied.error(), "a 403 is an answer the model should read, not a tool failure");
        assertTrue(denied.content().contains("\"status\":403") && denied.content().contains("not allowed"), denied.content());
        f.with("ai.result-max-chars", "1000");
        f.http.on("GET", "wallet.test/wallet/transactions", 200, "{\"rows\":\"" + "y".repeat(5000) + "\"}");
        ToolResult big = tool.run(ctx(f.alice), Js.parse("{\"service\":\"wallet\",\"method\":\"GET\",\"path\":\"/wallet/transactions\"}"));
        assertTrue(big.content().contains("\"truncated\":true") && big.content().contains("Ask for less"), big.content().substring(0, 200));
        assertTrue(big.content().length() < 2000);
    }

    @Test
    void callApiRefusesFileUploads() {
        CallApiTool tool = new CallApiTool(f.catalog, f.gateway, f.policy, f.settings, f.library);
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"service\":\"messenger\",\"method\":\"POST\",\"path\":\"/api/media/upload\"}"));
        assertTrue(r.error());
        assertTrue(r.content().contains("file upload"), r.content());
        assertEquals(0, f.http.sent.size());
    }

    @Test
    void searchHidesWhatThePersonCannotUseOrIsBlocked() {
        SearchApiTool tool = new SearchApiTool(f.catalog, f.policy);
        Principal dev = new Principal(Principal.Kind.DEVELOPER, "d1", "", "DEVELOPER", "dev-token", null);
        String forDev = tool.run(ctx(dev), Js.parse("{\"query\":\"transfer money wallet\"}")).content();
        assertFalse(forDev.contains("\"service\":\"wallet\""), forDev);
        String forAlice = tool.run(ctx(f.alice), Js.parse("{\"query\":\"transfer money\",\"limit\":25}")).content();
        assertTrue(forAlice.contains("/wallet/transfer"), forAlice);
        assertFalse(forAlice.contains("\"path\":\"/internal/"), "internal endpoints are blocked and never offered");
    }

    @Test
    void describeShowsFields() {
        DescribeApiTool tool = new DescribeApiTool(f.catalog);
        String out = tool.run(ctx(f.alice), Js.parse("{\"service\":\"wallet\",\"method\":\"POST\",\"path\":\"/wallet/transfer\"}")).content();
        assertTrue(out.contains("amount") && out.contains("recipientAccountNumber"), out);
    }

    @Test
    void whoAmIAndTimeNeedNoApproval() {
        InfoTools.CurrentTime time = new InfoTools.CurrentTime();
        ToolResult t = time.run(ctx(f.alice), Js.parse("{}"));
        assertFalse(t.error());
        assertTrue(t.content().contains("Africa/Nairobi"), t.content());
        assertEquals(Risk.READ, time.risk(Js.parse("{}")));
    }

    private com.premisave.ai.model.Report report(String owner, String name, String format, String content) {
        com.premisave.ai.model.Report r = new com.premisave.ai.model.Report();
        r.id = "rep-" + name;
        r.userId = owner;
        r.title = name;
        r.format = format;
        r.filename = name + "." + format;
        r.content = content;
        f.library.save(r);
        return r;
    }

    @Test
    void anEmailCanCarryTheSendersOwnReportsAsFiles() {
        report(f.alice.owner(), "rent", "csv", "unit,rent\nA1,100\n");
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        JsonNode in = Js.parse("{\"to\":\"jane@example.com\",\"subject\":\"Rent roll\",\"body\":\"Attached.\",\"report_ids\":\"rep-rent\"}");
        assertTrue(tool.summary(in).contains("1 report(s) attached"));
        ToolResult r = tool.run(ctx(f.alice), in);
        assertFalse(r.error(), r.content());
        Mailer.Mail mail = f.mailer.sent.get(0);
        assertEquals(1, mail.attachments().size());
        assertEquals("rent.csv", mail.attachments().get(0).filename());
        assertEquals("text/csv; charset=utf-8", mail.attachments().get(0).contentType());
        assertEquals("unit,rent\nA1,100\n", new String(mail.attachments().get(0).data(), java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(mail.html().contains("rent.csv") && mail.html().contains(">Report<") && mail.text().contains("- rent.csv"), mail.html());
        assertTrue(r.content().contains("\"attached\":1"), r.content());
    }

    @Test
    void anotherPersonsReportCanNeverBeAttached() {
        report(f.bob.owner(), "secret", "csv", "bob's data");
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"to\":\"jane@example.com\",\"subject\":\"s\",\"body\":\"b\",\"report_ids\":\"rep-secret\"}"));
        assertTrue(r.error());
        assertTrue(f.mailer.sent.isEmpty(), "nothing is sent");
        assertFalse(r.content().contains("bob's data"));
    }

    @Test
    void reportLimitsAreEnforced() {
        for (String n : new String[] {"a", "b", "c", "d"}) {
            report(f.alice.owner(), n, "txt", "x");
        }
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        assertNotNull(tool.refusal(Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"body\":\"b\",\"report_ids\":\"rep-a,rep-b,rep-c,rep-d\"}")));
        report(f.alice.owner(), "big", "txt", "x".repeat(SendEmailTool.MAX_ATTACHED_BYTES + 1));
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"body\":\"b\",\"report_ids\":\"rep-big\"}"));
        assertTrue(r.error());
        assertTrue(f.mailer.sent.isEmpty());
    }

    @Test
    void aSubjectWithLineBreaksCannotAddAHeader() {
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"Hello\\r\\nBcc: evil@x.co\",\"body\":\"b\"}"));
        assertFalse(r.error(), r.content());
        assertFalse(f.mailer.sent.get(0).subject().contains("\n") || f.mailer.sent.get(0).subject().contains("\r"), f.mailer.sent.get(0).subject());
    }

    @Test
    void htmlFromTheModelIsCleanedBeforeItIsSent() {
        SendEmailTool tool = new SendEmailTool(f.mailer, f.settings, f.library, f.composer);
        ToolResult r = tool.run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"html\":true,\"body\":\"<p>Hi</p><script>steal()</script><a href=\\\"javascript:steal()\\\">x</a>\"}"));
        assertFalse(r.error(), r.content());
        String html = f.mailer.sent.get(0).html();
        assertTrue(html.contains("Hi"));
        assertFalse(html.contains("steal()") || html.contains("javascript:"), html);
    }

    @Test
    void aFailingMailServerIsReportedWithoutTheRawServerText() {
        f.mailer.failWith = new RuntimeException("535 5.7.8 Username and Password not accepted for user alice");
        ToolResult r = new SendEmailTool(f.mailer, f.settings, f.library, f.composer).run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"body\":\"b\"}"));
        assertTrue(r.error());
        assertTrue(r.content().contains("could not be sent"), r.content());
        assertFalse(r.content().contains("535") || r.content().contains("alice") || r.content().contains("Password"), r.content());
        assertTrue(f.library.audit.get(0).error.contains("535"), "the administrator can still read the reason in the audit trail");
    }
}
