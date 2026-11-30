package com.premisave.ai.web;

import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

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

    @Test
    void aToolCallShowsParsedInputAndCutsLongOutput() {
        ToolCallRecord r = new ToolCallRecord();
        r.id = "c1";
        r.name = "call_api";
        r.status = ToolCallRecord.DONE;
        r.input = "{\"path\":\"/x\",\"body\":{\"password\":\"p\"}}";
        r.output = "x".repeat(Views.OUTPUT_VIEW_CHARS + 10);
        Map<String, Object> m = Views.toolCall(r);
        assertTrue(m.get("input").toString().contains("/x"));
        assertFalse(m.get("input").toString().contains("\"p\""));
        assertEquals(Boolean.TRUE, m.get("outputCut"));
        assertEquals(Views.OUTPUT_VIEW_CHARS, ((String) m.get("output")).length());
        r.output = "{\"ok\":true}";
        assertEquals(Boolean.FALSE, Views.toolCall(r).get("outputCut"));
    }

    @Test
    void aPendingCallSaysItNeedsApprovalAndTheProvidersThinkingIsNeverShown() {
        ChatMessage c = new ChatMessage();
        c.id = "m";
        c.role = "assistant";
        c.reasoning = "private thoughts";
        ToolCallRecord r = new ToolCallRecord();
        r.id = "c1";
        r.status = ToolCallRecord.PENDING;
        c.toolCalls.add(r);
        Map<String, Object> m = Views.message(c);
        assertFalse(m.toString().contains("private thoughts"));
        assertEquals(Boolean.TRUE, ((Map<?, ?>) ((java.util.List<?>) m.get("toolCalls")).get(0)).get("needsApproval"));
    }
}
