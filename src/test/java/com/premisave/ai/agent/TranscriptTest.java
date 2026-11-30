package com.premisave.ai.agent;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.ToolCallRecord;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranscriptTest {

    private long seq = 0;
    private final Map<String, Attachment> files = new java.util.HashMap<>();

    private ChatMessage user(String text) {
        ChatMessage m = new ChatMessage();
        m.id = "m" + (++seq);
        m.seq = seq;
        m.role = "user";
        m.content = text;
        return m;
    }

    private ChatMessage assistant(String text, ToolCallRecord... calls) {
        ChatMessage m = new ChatMessage();
        m.id = "m" + (++seq);
        m.seq = seq;
        m.role = "assistant";
        m.content = text;
        m.toolCalls.addAll(List.of(calls));
        return m;
    }

    private static ToolCallRecord call(String id, String status, String output) {
        ToolCallRecord r = new ToolCallRecord();
        r.id = id;
        r.name = "call_api";
        r.input = "{\"path\":\"/x\"}";
        r.status = status;
        r.output = output;
        return r;
    }

    private List<Llm.Message> build(List<ChatMessage> all, int limit) {
        return Transcript.build(all, limit, id -> Optional.ofNullable(files.get(id)), id -> Optional.empty(), true);
    }

    @Test
    void aFinishedCallBecomesAnAssistantMessageAndItsResult() {
        List<Llm.Message> out = build(List.of(user("hi"), assistant("looking", call("c1", ToolCallRecord.DONE, "{\"a\":1}")), assistant("done")), 40);
        assertEquals(4, out.size());
        assertEquals("user", out.get(0).role());
        assertEquals("assistant", out.get(1).role());
        assertEquals("c1", out.get(1).toolCalls().get(0).id());
        assertEquals("tool", out.get(2).role());
        assertEquals("{\"a\":1}", out.get(2).toolResults().get(0).content());
        assertFalse(out.get(2).toolResults().get(0).error());
        assertEquals("done", out.get(3).text());
    }

    @Test
    void failedDeniedAndUnfinishedCallsAreErrorsTheModelCanSee() {
        List<Llm.Message> out = build(List.of(user("hi"), assistant("",
                call("a", ToolCallRecord.ERROR, "{\"error\":\"nope\"}"), call("b", ToolCallRecord.DENIED, "{\"error\":\"declined\"}"),
                call("c", ToolCallRecord.PENDING, null), call("d", ToolCallRecord.RUNNING, null))), 40);
        List<Llm.ToolResult> r = out.get(2).toolResults();
        assertEquals(4, r.size());
        for (Llm.ToolResult x : r) {
            assertTrue(x.error(), x.callId());
        }
        assertTrue(r.get(2).content().contains("did not finish"));
    }

    @Test
    void theWindowStartsAtAMessageFromThePerson() {
        List<ChatMessage> all = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            all.add(user("q" + i));
            all.add(assistant("a" + i));
        }
        List<Llm.Message> out = build(all, 3);
        assertEquals("user", out.get(0).role());
        assertEquals("q3", out.get(0).text());
        assertEquals(2, out.size());
    }

    @Test
    void aLongTurnKeepsItsQuestion() {
        List<ChatMessage> all = new ArrayList<>();
        all.add(user("old"));
        all.add(assistant("old answer"));
        all.add(user("the long task"));
        for (int i = 0; i < 6; i++) {
            all.add(assistant("", call("c" + i, ToolCallRecord.DONE, "{}")));
        }
        List<Llm.Message> out = build(all, 2);
        assertEquals("user", out.get(0).role());
        assertEquals("the long task", out.get(0).text());
        assertEquals(1 + 6 * 2, out.size());
    }

    @Test
    void failedAnswersWithoutCallsAreLeftOut() {
        ChatMessage failed = assistant("");
        failed.status = "error";
        failed.error = "refused";
        List<Llm.Message> out = build(List.of(user("hi"), failed, user("again")), 40);
        assertEquals(2, out.size());
        assertEquals("again", out.get(1).text());
    }

    @Test
    void textFilesAreAddedAndPicturesAreSentOnlyOnTheLatestMessageThatHasOne() {
        Attachment txt = new Attachment();
        txt.id = "t";
        txt.name = "notes.txt";
        txt.contentType = "text/plain";
        txt.text = "hello from the file";
        files.put("t", txt);
        for (String id : List.of("p1", "p2")) {
            Attachment img = new Attachment();
            img.id = id;
            img.name = id + ".png";
            img.contentType = "image/png";
            img.dataBase64 = "QUJD";
            files.put(id, img);
        }
        ChatMessage a = user("see this");
        a.attachments.add(new AttachmentRef("t", "notes.txt", "text/plain", 5));
        a.attachments.add(new AttachmentRef("p1", "p1.png", "image/png", 3));
        ChatMessage b = user("and this");
        b.attachments.add(new AttachmentRef("p2", "p2.png", "image/png", 3));
        List<Llm.Message> out = build(List.of(a, assistant("ok"), b), 40);
        assertTrue(out.get(0).text().contains("hello from the file"));
        assertEquals(0, out.get(0).images().size());
        assertTrue(out.get(0).text().contains("p1.png"));
        assertEquals(1, out.get(2).images().size());
    }

    @Test
    void aMissingFileIsMentionedNotFatal() {
        ChatMessage a = user("see this");
        a.attachments.add(new AttachmentRef("gone", "gone.txt", "text/plain", 5));
        List<Llm.Message> out = build(List.of(a), 40);
        assertTrue(out.get(0).text().contains("no longer available"));
    }

    @Test
    void theProvidersThinkingTravelsWithItsCalls() {
        ChatMessage a = assistant("", call("c1", ToolCallRecord.DONE, "{}"));
        a.reasoning = "I should look it up";
        List<Llm.Message> out = build(List.of(user("hi"), a), 40);
        assertEquals("I should look it up", out.get(1).reasoning());
    }
}
