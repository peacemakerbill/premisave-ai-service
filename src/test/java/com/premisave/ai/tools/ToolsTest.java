package com.premisave.ai.tools;

import com.premisave.ai.security.Principal;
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

    private static class FakeMailer implements Mailer {
        final List<String> sent = new ArrayList<>();
        boolean configured = true;

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public String from() {
            return "noreply@premisave.test";
        }

        @Override
        public void send(String replyTo, List<String> to, String subject, String body, boolean html) {
            sent.add(replyTo + "|" + String.join(",", to) + "|" + subject + "|" + body);
        }
    }

    private ToolContext ctx(Principal p) {
        return new ToolContext(p, "conv-1", "Africa/Nairobi", "approver");
    }

    @Test
    void emailAlwaysAsksAndCarriesThePersonsReplyAddress() {
        FakeMailer mailer = new FakeMailer();
        SendEmailTool tool = new SendEmailTool(mailer, f.settings, f.library);
        JsonNode in = Js.parse("{\"to\":\"jane@example.com, joe@example.com\",\"subject\":\"Rent\",\"body\":\"Please pay.\"}");
        assertEquals(Risk.EMAIL, tool.risk(in));
        assertNull(tool.refusal(in));
        assertTrue(f.policy.needsApproval(tool.risk(in)));
        assertTrue(tool.summary(in).contains("jane@example.com"));
        ToolResult r = tool.run(ctx(f.alice), in);
        assertFalse(r.error(), r.content());
        assertEquals(1, mailer.sent.size());
        assertTrue(mailer.sent.get(0).startsWith("alice@example.com|jane@example.com,joe@example.com|Rent|Please pay."));
        assertTrue(mailer.sent.get(0).contains("Sent with Premisave AI for alice@example.com"));
        assertEquals("EMAIL", f.library.audit.get(0).risk);
        assertEquals("approver", f.library.audit.get(0).approvedBy);
        assertTrue(f.library.audit.get(0).ok);
    }

    @Test
    void emailChecksAddressesAndAllowedDomains() {
        SendEmailTool tool = new SendEmailTool(new FakeMailer(), f.settings, f.library);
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
        FakeMailer mailer = new FakeMailer();
        mailer.configured = false;
        ToolResult r = new SendEmailTool(mailer, f.settings, f.library).run(ctx(f.alice), Js.parse("{\"to\":\"a@b.co\",\"subject\":\"s\",\"body\":\"b\"}"));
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
}
