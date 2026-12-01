package com.premisave.ai.web;

import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewsTest {

    @Test
    void secretsAreHiddenAtAnyDepth() {
        JsonNode in = Js.parse("{\"email\":\"a@b.c\",\"password\":\"hunter2\",\"nested\":{\"apiKey\":\"sk-123\",\"Authorization\":\"Bearer abc\",\"items\":[{\"accessToken\":\"t\"}]},\"pin\":\"1234\",\"mapping\":\"keep\",\"tokenCount\":0}");
        String out = Views.redact(in).toString();
        assertFalse(out.contains("hunter2") || out.contains("sk-123") || out.contains("Bearer abc") || out.contains("1234"), out);
        assertTrue(out.contains("a@b.c") && out.contains("keep"), out);
    }

    private static ToolCallRecord payment(String status) {
        ToolCallRecord r = new ToolCallRecord();
        r.id = "c1";
        r.name = "call_api";
        r.status = status;
        r.risk = "MONEY";
        r.kind = "money";
        r.title = "Move money";
        r.details.add(new ToolCallRecord.Detail("Amount", "500"));
        r.details.add(new ToolCallRecord.Detail("Recipient account number", "ACC1"));
        r.summary = "POST wallet/wallet/transfer  body {\"amount\":500}";
        r.input = "{\"service\":\"wallet\",\"method\":\"POST\",\"path\":\"/wallet/transfer\",\"body\":{\"amount\":500,\"password\":\"p\"}}";
        r.output = "{\"status\":200,\"ok\":true,\"body\":{\"balance\":9500,\"internalRef\":\"x-77\"}}";
        r.approvedBy = "user-alice";
        return r;
    }

    @Test
    void anActionShowsAPlainTitleAndNeverTheEndpointOrThePayload() {
        Map<String, Object> m = Views.toolCall(payment(ToolCallRecord.DONE));
        String shown = m.toString();
        assertEquals("Move money", m.get("title"));
        assertEquals("money", m.get("kind"));
        assertEquals("Done", m.get("result"));
        for (String secret : new String[] {"/wallet/transfer", "wallet/wallet", "POST", "password", "internalRef", "balance", "x-77", "user-alice", "9500", "input", "output"}) {
            assertFalse(shown.contains(secret), secret + " in " + shown);
        }
    }

    @Test
    void theFactsOfAnActionAreShownOnlyWhileItWaitsForAYes() {
        Map<String, Object> waiting = Views.toolCall(payment(ToolCallRecord.PENDING));
        assertEquals(Boolean.TRUE, waiting.get("needsApproval"));
        assertTrue(waiting.get("details").toString().contains("Amount") && waiting.get("details").toString().contains("500"), waiting.toString());
        Map<String, Object> done = Views.toolCall(payment(ToolCallRecord.DONE));
        assertTrue(((List<?>) done.get("details")).isEmpty(), done.toString());
    }

    @Test
    void aRefusedCallShowsAPlainReasonNotTheServicesWords() {
        ToolCallRecord r = payment(ToolCallRecord.DONE);
        r.output = "{\"status\":403,\"ok\":false,\"body\":{\"message\":\"Access denied for role CLIENT on com.premisave.wallet.TransferController\"}}";
        Map<String, Object> m = Views.toolCall(r);
        assertEquals("ERROR", m.get("status"));
        assertEquals("You are not allowed to do that", m.get("result"));
        assertFalse(m.toString().contains("TransferController"), m.toString());
    }

    @Test
    void aReportCallCarriesTheReportToOpen() {
        ToolCallRecord r = new ToolCallRecord();
        r.id = "c2";
        r.name = "create_report";
        r.status = ToolCallRecord.DONE;
        r.output = "{\"reportId\":\"rep-1\",\"title\":\"Rent\",\"format\":\"csv\",\"filename\":\"rent.csv\",\"bytes\":12345,\"downloadUrl\":\"/api/ai/reports/rep-1/download\"}";
        Map<String, Object> m = Views.toolCall(r);
        assertEquals("report", m.get("kind"));
        assertEquals("rep-1", ((Map<?, ?>) m.get("report")).get("id"));
        assertEquals(12345L, ((Map<?, ?>) m.get("report")).get("size"));
        assertFalse(m.toString().contains("downloadUrl") || m.toString().contains("/api/ai"), m.toString());
    }

    @Test
    void aCallSavedBeforeTheseFieldsExistedStillGetsATitle() {
        ToolCallRecord r = new ToolCallRecord();
        r.id = "old";
        r.name = "call_api";
        r.risk = "WRITE";
        r.status = ToolCallRecord.DONE;
        Map<String, Object> m = Views.toolCall(r);
        assertEquals("Make a change", m.get("title"));
        assertEquals("change", m.get("kind"));
    }

    @Test
    void aMessageNeverNamesTheModelTheProviderOrTheTokens() {
        ChatMessage c = new ChatMessage();
        c.id = "m";
        c.role = "assistant";
        c.content = "Done.";
        c.reasoning = "private thoughts";
        c.provider = "ANTHROPIC";
        c.model = "claude-sonnet-5-5";
        c.inputTokens = 1200;
        c.outputTokens = 300;
        c.error = "Claude answered with an error (529) from https://api.anthropic.com";
        ToolCallRecord r = new ToolCallRecord();
        r.id = "c1";
        r.status = ToolCallRecord.PENDING;
        c.toolCalls.add(r);
        Map<String, Object> m = Views.message(c);
        String shown = m.toString();
        assertFalse(shown.contains("private thoughts"));
        for (String leak : new String[] {"ANTHROPIC", "claude", "Claude", "anthropic", "inputTokens", "outputTokens", "provider", "model"}) {
            assertFalse(shown.contains(leak), leak + " in " + shown);
        }
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((List<?>) m.get("toolCalls")).get(0)).get("needsApproval"));
    }

    @Test
    void aConversationNeverNamesTheModel() {
        Conversation c = new Conversation();
        c.id = "x";
        c.lastProvider = "DEEPSEEK";
        c.lastModel = "deepseek-v4-pro";
        c.runError = "DeepSeek could not be reached: Connection refused localhost:8092";
        String shown = Views.conversation(c).toString();
        assertFalse(shown.toLowerCase().contains("deepseek") || shown.contains("localhost") || shown.contains("lastModel"), shown);
    }

    @Test
    void anAssistantAnswerThatClaimsAMakerIsCleaned() {
        ChatMessage c = new ChatMessage();
        c.id = "m";
        c.role = "assistant";
        c.content = "I'm Claude, an AI assistant made by Anthropic. Your balance is KES 1,200.";
        String shown = String.valueOf(Views.message(c).get("content"));
        assertFalse(shown.contains("Claude") || shown.contains("Anthropic"), shown);
        assertTrue(shown.contains("Premisave AI") && shown.contains("KES 1,200"), shown);
    }
}
