package com.premisave.ai.agent;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.llm.LlmException;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.support.Fixture;
import com.premisave.ai.support.ScriptedLlm;
import com.premisave.ai.tools.Risk;
import com.premisave.ai.tools.Tool;
import com.premisave.ai.tools.ToolContext;
import com.premisave.ai.tools.ToolResult;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Streaming, lookups that run together, and prompt caching. */
class AgentSpeedTest {

    static final String TZ = "Africa/Nairobi";

    /** A lookup that only finishes when [size] lookups are inside it at once, so it proves they ran together. */
    private static Tool meeting(String name, Risk risk, CyclicBarrier barrier, List<String> order) {
        return new Tool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "A lookup used by a test";
            }

            @Override
            public JsonNode schema() {
                return Js.parse("{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"string\"}}}");
            }

            @Override
            public Risk risk(JsonNode input) {
                return risk;
            }

            @Override
            public ToolResult run(ToolContext ctx, JsonNode input) {
                try {
                    barrier.await(1500, TimeUnit.MILLISECONDS);
                } catch (Exception e) {
                    return ToolResult.fail("ran alone");
                }
                order.add(Js.str(input, "n"));
                return ToolResult.ok("{\"n\":\"" + Js.str(input, "n") + "\"}");
            }
        };
    }

    private static Tool stubborn(String name, AtomicInteger running, AtomicInteger most, Risk risk) {
        return new Tool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "Counts how many run at once";
            }

            @Override
            public JsonNode schema() {
                return Js.parse("{\"type\":\"object\",\"properties\":{}}");
            }

            @Override
            public Risk risk(JsonNode input) {
                return risk;
            }

            @Override
            public ToolResult run(ToolContext ctx, JsonNode input) {
                int now = running.incrementAndGet();
                most.accumulateAndGet(now, Math::max);
                try {
                    Thread.sleep(120);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                running.decrementAndGet();
                return ToolResult.ok("{\"ok\":true}");
            }
        };
    }

    private static ChatMessage withCalls(Fixture f, String id) {
        for (ChatMessage m : f.chats.messages(id)) {
            if (!m.toolCalls.isEmpty()) {
                return m;
            }
        }
        throw new AssertionError("no message with calls");
    }

    private static String id(Fixture f, String text) {
        return f.agent.send(f.alice, null, text, null, null, TZ).conversation().id;
    }

    // ---- lookups together -----------------------------------------------------------------------------------------------

    @Test
    void lookupsThatOnlyReadRunAtTheSameTime() {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        Fixture f = new Fixture(List.of(meeting("lookup", Risk.READ, new CyclicBarrier(2), order)));
        f.llm.call("Two at once.", ScriptedLlm.tool("a", "lookup", "{\"n\":\"a\"}"), ScriptedLlm.tool("b", "lookup", "{\"n\":\"b\"}")).say("Both done.");
        String id = id(f, "look up both");
        ChatMessage m = withCalls(f, id);
        assertEquals(ToolCallRecord.DONE, m.toolCalls.get(0).status, m.toolCalls.get(0).output);
        assertEquals(ToolCallRecord.DONE, m.toolCalls.get(1).status, m.toolCalls.get(1).output);
        assertEquals(2, order.size());
    }

    @Test
    void theSwitchRunsThemOneAfterTheOther() {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        Fixture f = new Fixture(List.of(meeting("lookup", Risk.READ, new CyclicBarrier(2), order)));
        f.with("ai.parallel-tools", "false");
        f.llm.call("Two.", ScriptedLlm.tool("a", "lookup", "{\"n\":\"a\"}"), ScriptedLlm.tool("b", "lookup", "{\"n\":\"b\"}")).say("Done.");
        String id = id(f, "look up both");
        ChatMessage m = withCalls(f, id);
        assertEquals(ToolCallRecord.ERROR, m.toolCalls.get(0).status, "one at a time, so the first waited alone for a partner that never came");
        assertEquals(ToolCallRecord.ERROR, m.toolCalls.get(1).status);
    }

    @Test
    void theModelSeesTheAnswersInTheOrderItAsked() {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        Fixture f = new Fixture(List.of(meeting("lookup", Risk.READ, new CyclicBarrier(3), order)));
        f.llm.call("Three.", ScriptedLlm.tool("a", "lookup", "{\"n\":\"a\"}"), ScriptedLlm.tool("b", "lookup", "{\"n\":\"b\"}"),
                ScriptedLlm.tool("c", "lookup", "{\"n\":\"c\"}")).say("Done.");
        id(f, "three lookups");
        Llm.Message tool = f.llm.requests.get(1).messages().get(2);
        assertEquals(List.of("a", "b", "c"), tool.toolResults().stream().map(Llm.ToolResult::callId).toList());
        assertTrue(tool.toolResults().get(0).content().contains("\"n\":\"a\""), tool.toolResults().get(0).content());
        assertTrue(tool.toolResults().get(2).content().contains("\"n\":\"c\""));
    }

    @Test
    void atMostFourRunTogether() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        Fixture f = new Fixture(List.of(stubborn("count", running, most, Risk.READ)));
        Llm.ToolCall[] calls = new Llm.ToolCall[7];
        for (int i = 0; i < calls.length; i++) {
            calls[i] = ScriptedLlm.tool("c" + i, "count", "{}");
        }
        f.llm.call("Many.", calls).say("Done.");
        String id = id(f, "many lookups");
        assertEquals(7, withCalls(f, id).toolCalls.stream().filter(c -> ToolCallRecord.DONE.equals(c.status)).count());
        assertTrue(most.get() >= 2, "they did overlap");
        assertTrue(most.get() <= 4, "but never more than four, saw " + most.get());
    }

    @Test
    void aCallThatChangesThingsNeverRunsBesideAnother() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        // SAFE needs no approval, and it is not a plain read, so each one runs alone.
        Fixture f = new Fixture(List.of(stubborn("save", running, most, Risk.SAFE)));
        f.llm.call("Three saves.", ScriptedLlm.tool("a", "save", "{}"), ScriptedLlm.tool("b", "save", "{}"), ScriptedLlm.tool("c", "save", "{}")).say("Done.");
        String id = id(f, "save three");
        assertEquals(3, withCalls(f, id).toolCalls.stream().filter(c -> ToolCallRecord.DONE.equals(c.status)).count());
        assertEquals(1, most.get());
    }

    @Test
    void aLookupThatCrashesDoesNotSpoilTheOthers() {
        Tool crash = new Tool() {
            @Override
            public String name() {
                return "crash";
            }

            @Override
            public String description() {
                return "Always fails";
            }

            @Override
            public JsonNode schema() {
                return Js.parse("{\"type\":\"object\",\"properties\":{}}");
            }

            @Override
            public ToolResult run(ToolContext ctx, JsonNode input) {
                throw new IllegalStateException("secret internal detail");
            }
        };
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        Fixture f = new Fixture(List.of(crash, stubborn("count", running, most, Risk.READ)));
        f.llm.call("Both.", ScriptedLlm.tool("a", "crash", "{}"), ScriptedLlm.tool("b", "count", "{}")).say("Done.");
        String id = id(f, "go");
        ChatMessage m = withCalls(f, id);
        assertEquals(ToolCallRecord.ERROR, m.toolCalls.get(0).status);
        assertFalse(m.toolCalls.get(0).output.contains("secret internal detail"));
        assertEquals(ToolCallRecord.DONE, m.toolCalls.get(1).status);
        assertEquals(Conversation.IDLE, f.conversations.owned(f.alice, id).runState);
    }

    // ---- streaming ------------------------------------------------------------------------------------------------------

    @Test
    void theAnswerIsSavedAsItIsWrittenAndFinishedInTheSameMessage() {
        Fixture f = new Fixture();
        f.llm.say("Your balance is KES 1,200.");
        List<String> seenContent = new ArrayList<>();
        List<String> seenStatus = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        f.llm.afterPiece = () -> {
            for (ChatMessage m : f.chats.messages(f.chats.lastConversationId())) {
                if ("assistant".equals(m.role)) {
                    seenContent.add(m.content);
                    seenStatus.add(m.status);
                    counts.add((int) f.chats.messages(m.conversationId).stream().filter(x -> "assistant".equals(x.role)).count());
                }
            }
        };
        String id = id(f, "balance?");
        assertFalse(seenContent.isEmpty(), "the message existed while the model was still writing");
        assertEquals("running", seenStatus.get(0));
        assertEquals("Your", seenContent.get(0).substring(0, 4));
        assertTrue(counts.stream().allMatch(c -> c == 1), "one message, never a second one");
        List<ChatMessage> all = f.chats.messages(id);
        assertEquals(2, all.size());
        assertEquals("Your balance is KES 1,200.", all.get(1).content);
        assertEquals("done", all.get(1).status);
        assertEquals("ANTHROPIC", all.get(1).provider);
        assertEquals(List.of(true), f.llm.streamed);
    }

    @Test
    void theWordsSavedMidwayAreCleanedLikeTheFinalOnes() {
        Fixture f = new Fixture();
        f.llm.pieces(1000).say("I am Claude, made by Anthropic.");
        f.llm.afterPiece = () -> {
            for (ChatMessage m : f.chats.messages(f.chats.lastConversationId())) {
                if ("assistant".equals(m.role)) {
                    assertFalse(m.content.contains("Anthropic"), m.content);
                }
            }
        };
        String id = id(f, "who made you");
        assertFalse(f.chats.messages(id).get(1).content.contains("Anthropic"));
    }

    @Test
    void anAnswerWithCallsKeepsItsWordsAndGainsTheCallsOnTheSameMessage() {
        Fixture f = new Fixture();
        f.http.on("GET", "messenger.test/api/users/me", 200, "{\"id\":\"user-alice\"}");
        f.llm.call("Checking your account.", "call_api", AgentLoopTest.ME).say("You are Alice.");
        String id = id(f, "who am I");
        List<ChatMessage> all = f.chats.messages(id);
        assertEquals(3, all.size(), "the question, one message with words and a call, and the answer");
        assertEquals("Checking your account.", all.get(1).content);
        assertEquals(1, all.get(1).toolCalls.size());
        assertEquals(ToolCallRecord.DONE, all.get(1).toolCalls.get(0).status);
        assertEquals("You are Alice.", all.get(2).content);
    }

    @Test
    void aMessageThatIsOnlyCallsIsCreatedWhenTheyArrive() {
        Fixture f = new Fixture();
        f.http.on("GET", "messenger.test/api/users/me", 200, "{\"id\":\"user-alice\"}");
        f.llm.call("", "call_api", AgentLoopTest.ME).say("Done.");
        String id = id(f, "who am I");
        assertEquals(3, f.chats.messages(id).size());
        assertEquals("", f.chats.messages(id).get(1).content);
    }

    @Test
    void stopWhileTheAnswerIsBeingWrittenKeepsWhatWasWrittenAndEndsTheRun() throws Exception {
        Fixture f = new Fixture();
        f.llm.pieces(5).say("This is a very long answer that the person does not want to wait for.").say("never asked for");
        int[] pieces = {0};
        f.llm.afterPiece = () -> {
            pieces[0]++;
            if (pieces[0] == 1) {
                f.chats.requestCancel(f.chats.lastConversationId());
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        String id = id(f, "tell me everything");
        assertEquals(Conversation.IDLE, f.conversations.owned(f.alice, id).runState);
        assertEquals(1, f.llm.requests.size());
        ChatMessage m = f.chats.messages(id).get(1);
        assertEquals("stopped", m.status);
        assertTrue(m.content.startsWith("This "), m.content);
        assertTrue(m.content.length() < 40, "cut short: " + m.content);
        assertTrue(pieces[0] <= 3, "the stream was ended, not read to the end: " + pieces[0]);
    }

    @Test
    void aFailureAfterSomeWordsLeavesOnlyTheErrorAndNoHalfAnswer() {
        Fixture f = new Fixture();
        f.llm.partial("Your balance is", new LlmException(LlmException.Kind.SERVER, ProviderId.ANTHROPIC, 500, "down"));
        String id = id(f, "balance?");
        assertEquals(Conversation.ERROR, f.conversations.owned(f.alice, id).runState);
        for (ChatMessage m : f.chats.messages(id)) {
            assertFalse(m.content != null && m.content.contains("Your balance is"), "the half answer is gone");
        }
        ChatMessage last = f.chats.messages(id).get(f.chats.messages(id).size() - 1);
        assertEquals("error", last.status);
        assertNotNull(last.error);
    }

    @Test
    void aStreamThatBreaksIsAskedAgainWholeAndTheRunSucceeds() {
        Fixture f = new Fixture();
        f.llm.partial("Half an ans", new LlmException(LlmException.Kind.NETWORK, ProviderId.ANTHROPIC, 0, "reset")).say("The whole answer.");
        String id = id(f, "hi");
        assertEquals(Conversation.IDLE, f.conversations.owned(f.alice, id).runState);
        List<ChatMessage> all = f.chats.messages(id);
        assertEquals(2, all.size());
        assertEquals("The whole answer.", all.get(1).content);
    }

    @Test
    void withStreamingOffTheAnswerArrivesInOnePiece() {
        Fixture f = new Fixture();
        f.with("ai.stream", "false");
        f.llm.say("Whole.");
        int[] saves = {0};
        f.llm.afterPiece = () -> saves[0]++;
        String id = id(f, "hi");
        assertEquals(0, saves[0]);
        assertEquals(List.of(false), f.llm.streamed);
        assertEquals("Whole.", f.chats.messages(id).get(1).content);
    }

    // ---- caching --------------------------------------------------------------------------------------------------------

    @Test
    void theRequestAsksForCachingUnlessItIsSwitchedOff() {
        Fixture f = new Fixture();
        f.llm.say("one");
        id(f, "hi");
        assertTrue(f.llm.requests.get(0).cache());
        Fixture g = new Fixture();
        g.with("ai.prompt-cache", "false");
        g.llm.say("two");
        id(g, "hi");
        assertFalse(g.llm.requests.get(0).cache());
    }

    @Test
    void theClockIsTheLastThingInTheInstructionsSoEverythingBeforeItCanBeCached() {
        Fixture f = new Fixture();
        f.llm.say("one");
        id(f, "hi");
        String system = f.llm.requests.get(0).system();
        int at = system.indexOf(Llm.VOLATILE);
        assertTrue(at > 0);
        assertEquals(at, system.lastIndexOf(Llm.VOLATILE), "the marker appears once");
        String after = system.substring(at + Llm.VOLATILE.length());
        assertEquals(1, after.strip().lines().count(), "only the clock follows: " + after);
    }
}
