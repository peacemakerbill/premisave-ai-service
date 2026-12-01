package com.premisave.ai.llm;

import com.premisave.ai.support.FakeTransport;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamingClientsTest {

    private final FakeTransport http = new FakeTransport();
    private final AnthropicClient claude = new AnthropicClient(http, 0);
    private final OpenAiClient openai = new OpenAiClient(ProviderId.OPENAI, http, 0);
    private final OpenAiClient deepseek = new OpenAiClient(ProviderId.DEEPSEEK, http, 0);

    private static Llm.Config config(ProviderId id) {
        return new Llm.Config(id, "key-123456789", "model-a", "https://x.test", 1024, null);
    }

    private static Llm.Request request(boolean cache) {
        return new Llm.Request("Be brief.\n## Now\nMonday 09:15", List.of(Llm.Message.user("hello", List.of())),
                List.of(new Llm.Tool("call_api", "Call a service", Js.parse("{\"type\":\"object\"}"))), cache);
    }

    private static final class Words implements Llm.Sink {
        final List<String> pieces = new ArrayList<>();
        int resets;

        @Override
        public void text(String delta) {
            pieces.add(delta);
        }

        @Override
        public void reset() {
            resets++;
        }

        String all() {
            return String.join("", pieces);
        }
    }

    private static String sse(String... events) {
        StringBuilder sb = new StringBuilder();
        for (String e : events) {
            sb.append("data: ").append(e).append("\n\n");
        }
        return sb.toString();
    }

    // ---- Claude ---------------------------------------------------------------------------------------------------------

    private static final String CLAUDE_STREAM = "event: message_start\n"
            + sse("{\"type\":\"message_start\",\"message\":{\"model\":\"claude-real\",\"usage\":{\"input_tokens\":25,\"cache_read_input_tokens\":1000,\"cache_creation_input_tokens\":50,\"output_tokens\":1}}}",
            "{\"type\":\"ping\"}",
            "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
            "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Looking \"}}",
            "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"now.\"}}",
            "{\"type\":\"content_block_stop\",\"index\":0}",
            "{\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"call_api\",\"input\":{}}}",
            "{\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"path\\\":\"}}",
            "{\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"\\\"/wallet\\\"}\"}}",
            "{\"type\":\"content_block_stop\",\"index\":1}",
            "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"tool_use\"},\"usage\":{\"output_tokens\":40}}",
            "{\"type\":\"message_stop\"}");

    @Test
    void claudeStreamGivesWordsAsTheyComeAndTheWholeAnswerAtTheEnd() {
        http.on("POST", "/v1/messages", 200, CLAUDE_STREAM);
        Words words = new Words();
        Llm.Response r = claude.stream(config(ProviderId.ANTHROPIC), request(false), words);
        assertEquals(List.of("Looking ", "now."), words.pieces);
        assertEquals("Looking now.", r.text());
        assertEquals("tool_use", r.stopReason());
        assertEquals("claude-real", r.model());
        assertEquals(1, r.toolCalls().size());
        assertEquals("toolu_1", r.toolCalls().get(0).id());
        assertEquals("call_api", r.toolCalls().get(0).name());
        assertEquals("/wallet", r.toolCalls().get(0).input().path("path").asString());
        assertEquals(1075, r.inputTokens(), "what was read fresh plus what came from the cache");
        assertEquals(40, r.outputTokens());
        JsonNode sent = Js.parse(http.sent.get(0).body());
        assertTrue(sent.path("stream").asBoolean());
    }

    @Test
    void claudeStreamThatEndsBeforeItIsCompleteIsAnError() {
        http.on("POST", "/v1/messages", 200, sse("{\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":3}}}",
                "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Half an ans\"}}"));
        Words words = new Words();
        LlmException e = assertThrows(LlmException.class, () -> claude.stream(config(ProviderId.ANTHROPIC), request(false), words));
        assertEquals(LlmException.Kind.NETWORK, e.kind());
        assertEquals("Half an ans", words.all());
    }

    @Test
    void claudeErrorEventInTheStreamIsReported() {
        http.on("POST", "/v1/messages", 200, sse("{\"type\":\"message_start\",\"message\":{}}",
                "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}"));
        LlmException e = assertThrows(LlmException.class, () -> claude.stream(config(ProviderId.ANTHROPIC), request(false), new Words()));
        assertEquals(LlmException.Kind.RATE_LIMIT, e.kind());
        assertTrue(e.worthTryingElsewhere());
    }

    @Test
    void claudeStreamRefusedUpFrontIsAnErrorLikeAnyOther() {
        http.on("POST", "/v1/messages", 401, "{\"error\":{\"message\":\"invalid x-api-key\"}}");
        LlmException e = assertThrows(LlmException.class, () -> claude.stream(config(ProviderId.ANTHROPIC), request(false), new Words()));
        assertEquals(LlmException.Kind.AUTH, e.kind());
    }

    @Test
    void claudeAnswerThatCameWholeIsStillUnderstood() {
        http.on("POST", "/v1/messages", 200, "{\"content\":[{\"type\":\"text\",\"text\":\"All at once\"}],\"usage\":{\"input_tokens\":3,\"output_tokens\":2},\"stop_reason\":\"end_turn\",\"model\":\"m\"}");
        Words words = new Words();
        Llm.Response r = claude.stream(config(ProviderId.ANTHROPIC), request(false), words);
        assertEquals("All at once", r.text());
        assertTrue(words.pieces.isEmpty(), "nothing streamed, the answer is returned whole");
    }

    @Test
    void aTemperatureTheModelRefusesIsDroppedInTheStreamToo() {
        FakeTransport t = new FakeTransport();
        t.on("POST", "/v1/messages", 400, "{\"error\":{\"message\":\"temperature is deprecated for this model\"}}");
        AnthropicClient c = new AnthropicClient(t, 0);
        assertThrows(LlmException.class, () -> c.stream(new Llm.Config(ProviderId.ANTHROPIC, "k", "m", "https://x.test", 100, 0.5), request(false), new Words()));
        assertEquals(2, t.sent.size());
        assertTrue(Js.parse(t.sent.get(0).body()).has("temperature"));
        assertFalse(Js.parse(t.sent.get(1).body()).has("temperature"));
    }

    @Test
    void claudeCachingKeepsTheClockOutOfTheCachedPart() {
        http.on("POST", "/v1/messages", 200, CLAUDE_STREAM);
        claude.stream(config(ProviderId.ANTHROPIC), request(true), new Words());
        JsonNode j = Js.parse(http.sent.get(0).body());
        JsonNode system = j.path("system");
        assertTrue(system.isArray());
        assertEquals(2, system.size());
        assertEquals("Be brief.", system.get(0).path("text").asString());
        assertEquals("ephemeral", system.get(0).path("cache_control").path("type").asString());
        assertTrue(system.get(1).path("text").asString().startsWith("## Now"), system.get(1).path("text").asString());
        assertTrue(system.get(1).path("text").asString().contains("Monday 09:15"));
        assertTrue(system.get(1).path("cache_control").isMissingNode(), "the clock is never cached");
        JsonNode last = j.path("messages").get(0).path("content");
        assertEquals("ephemeral", last.get(last.size() - 1).path("cache_control").path("type").asString(), "the end of the chat is a break too");
    }

    @Test
    void withoutCachingTheBodyIsTheSameAsBefore() {
        http.on("POST", "/v1/messages", 200, CLAUDE_STREAM);
        claude.stream(config(ProviderId.ANTHROPIC), request(false), new Words());
        String body = http.sent.get(0).body();
        JsonNode j = Js.parse(body);
        assertTrue(j.path("system").isString());
        assertFalse(body.contains("cache_control"));
    }

    @Test
    void cachingAddsTheCountsOfCachedTokensToANormalAnswerToo() {
        http.on("POST", "/v1/messages", 200, "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"usage\":{\"input_tokens\":5,\"cache_read_input_tokens\":200,\"output_tokens\":2},\"stop_reason\":\"end_turn\",\"model\":\"m\"}");
        Llm.Response r = claude.complete(config(ProviderId.ANTHROPIC), request(true));
        assertEquals(205, r.inputTokens());
    }

    // ---- OpenAI and DeepSeek --------------------------------------------------------------------------------------------

    private static final String OPENAI_STREAM = sse(
            "{\"model\":\"gpt-real\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Let me \"}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"check.\"}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_a\",\"type\":\"function\",\"function\":{\"name\":\"call_api\",\"arguments\":\"\"}}]}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{\\\"path\\\":\"}}]}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"/a\\\"}\"}}]}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"call_b\",\"type\":\"function\",\"function\":{\"name\":\"call_api\",\"arguments\":\"{\\\"path\\\":\\\"/b\\\"}\"}}]}}]}",
            "{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}",
            "{\"choices\":[],\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":30}}",
            "[DONE]");

    @Test
    void openAiStreamAssemblesWordsAndToolCallFragments() {
        http.on("POST", "/chat/completions", 200, OPENAI_STREAM);
        Words words = new Words();
        Llm.Response r = openai.stream(config(ProviderId.OPENAI), request(false), words);
        assertEquals(List.of("Let me ", "check."), words.pieces);
        assertEquals("Let me check.", r.text());
        assertEquals("tool_calls", r.stopReason());
        assertEquals("gpt-real", r.model());
        assertEquals(2, r.toolCalls().size());
        assertEquals("call_a", r.toolCalls().get(0).id());
        assertEquals("/a", r.toolCalls().get(0).input().path("path").asString());
        assertEquals("/b", r.toolCalls().get(1).input().path("path").asString());
        assertEquals(120, r.inputTokens());
        assertEquals(30, r.outputTokens());
        JsonNode sent = Js.parse(http.sent.get(0).body());
        assertTrue(sent.path("stream").asBoolean());
        assertTrue(sent.path("stream_options").path("include_usage").asBoolean());
    }

    @Test
    void deepSeekThinkingIsKeptForTheNextCallButNeverShown() {
        http.on("POST", "/chat/completions", 200, sse(
                "{\"choices\":[{\"delta\":{\"reasoning_content\":\"Hmm, \"}}]}",
                "{\"choices\":[{\"delta\":{\"reasoning_content\":\"the balance.\"}}]}",
                "{\"choices\":[{\"delta\":{\"content\":\"Your balance is 5.\"}}]}",
                "{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}",
                "[DONE]"));
        Words words = new Words();
        Llm.Response r = deepseek.stream(config(ProviderId.DEEPSEEK), request(false), words);
        assertEquals("Your balance is 5.", words.all());
        assertEquals("Hmm, the balance.", r.reasoning());
        assertNull(openai.parse("{\"choices\":[{\"message\":{\"content\":\"x\"},\"finish_reason\":\"stop\"}]}", "m").reasoning());
    }

    @Test
    void openAiStreamThatStopsBeforeTheEndIsAnError() {
        http.on("POST", "/chat/completions", 200, sse("{\"choices\":[{\"delta\":{\"content\":\"Half\"}}]}"));
        LlmException e = assertThrows(LlmException.class, () -> openai.stream(config(ProviderId.OPENAI), request(false), new Words()));
        assertEquals(LlmException.Kind.NETWORK, e.kind());
    }

    @Test
    void openAiErrorInTheStreamIsReported() {
        http.on("POST", "/chat/completions", 200, sse("{\"error\":{\"message\":\"The server had an error\"}}"));
        LlmException e = assertThrows(LlmException.class, () -> openai.stream(config(ProviderId.OPENAI), request(false), new Words()));
        assertEquals(LlmException.Kind.SERVER, e.kind());
    }

    @Test
    void openAiRefusingTheStreamRequestIsABadRequest() {
        http.on("POST", "/chat/completions", 400, "{\"error\":{\"message\":\"Unknown parameter: stream_options\"}}");
        LlmException e = assertThrows(LlmException.class, () -> openai.stream(config(ProviderId.OPENAI), request(false), new Words()));
        assertEquals(LlmException.Kind.BAD_REQUEST, e.kind());
    }

    @Test
    void openAiAnswerThatCameWholeIsStillUnderstood() {
        http.on("POST", "/chat/completions", 200, "{\"choices\":[{\"message\":{\"content\":\"Whole\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":1}}");
        Llm.Response r = openai.stream(config(ProviderId.OPENAI), request(false), new Words());
        assertEquals("Whole", r.text());
    }

    @Test
    void aClientThatCannotStreamJustAnswersWhole() {
        LlmClient plain = new LlmClient() {
            @Override
            public ProviderId id() {
                return ProviderId.OPENAI;
            }

            @Override
            public Llm.Response complete(Llm.Config config, Llm.Request request) {
                return new Llm.Response("whole", List.of(), "stop", 1, 1, "m", null);
            }

            @Override
            public List<String> models(Llm.Config config) {
                return List.of();
            }
        };
        Words words = new Words();
        assertEquals("whole", plain.stream(config(ProviderId.OPENAI), request(false), words).text());
        assertTrue(words.pieces.isEmpty());
    }
}
