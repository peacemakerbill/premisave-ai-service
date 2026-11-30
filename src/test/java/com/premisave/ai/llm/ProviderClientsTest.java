package com.premisave.ai.llm;

import com.premisave.ai.support.FakeTransport;
import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderClientsTest {

    private final FakeTransport http = new FakeTransport();
    private final AnthropicClient claude = new AnthropicClient(http, 0);
    private final OpenAiClient openai = new OpenAiClient(ProviderId.OPENAI, http, 0);
    private final OpenAiClient deepseek = new OpenAiClient(ProviderId.DEEPSEEK, http, 0);

    private static Llm.Config config(ProviderId id, String base) {
        return new Llm.Config(id, "key-123456789", "model-a", base, 1024, null);
    }

    private static Llm.Tool tool() {
        return new Llm.Tool("call_api", "Call a service", Js.parse("{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}"));
    }

    private static Llm.Request conversation() {
        Llm.ToolCall call = new Llm.ToolCall("call_1", "call_api", Js.parse("{\"path\":\"/wallet/balance\"}"));
        return new Llm.Request("You are Premisave AI.", List.of(
                Llm.Message.user("What is my balance?", List.of()),
                Llm.Message.assistant("Let me look.", List.of(call), "thinking about it"),
                Llm.Message.tool(List.of(new Llm.ToolResult("call_1", "call_api", "{\"balance\":1200}", false))),
                Llm.Message.user("And the picture?", List.of(new Llm.Image("image/png", "QUJD")))), List.of(tool()));
    }

    @Test
    void claudeRequestHasTheRightShape() {
        http.on("POST", "anthropic.test/v1/messages", 200, "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"usage\":{\"input_tokens\":3,\"output_tokens\":1},\"stop_reason\":\"end_turn\",\"model\":\"model-a\"}");
        claude.complete(config(ProviderId.ANTHROPIC, "https://anthropic.test"), conversation());
        FakeTransport.Sent s = http.sent.get(0);
        assertEquals("key-123456789", s.headers().get("x-api-key"));
        assertEquals("2023-06-01", s.headers().get("anthropic-version"));
        JsonNode j = Js.parse(s.body());
        assertEquals("You are Premisave AI.", j.path("system").asString());
        assertEquals(1024, j.path("max_tokens").asInt());
        assertEquals("call_api", j.path("tools").get(0).path("name").asString());
        assertEquals("object", j.path("tools").get(0).path("input_schema").path("type").asString());
        JsonNode m = j.path("messages");
        assertEquals(4, m.size());
        assertEquals("tool_use", m.get(1).path("content").get(1).path("type").asString());
        assertEquals("/wallet/balance", m.get(1).path("content").get(1).path("input").path("path").asString());
        assertEquals("user", m.get(2).path("role").asString());
        assertEquals("tool_result", m.get(2).path("content").get(0).path("type").asString());
        assertEquals("call_1", m.get(2).path("content").get(0).path("tool_use_id").asString());
        assertEquals("image", m.get(3).path("content").get(0).path("type").asString());
        assertEquals("QUJD", m.get(3).path("content").get(0).path("source").path("data").asString());
        assertFalse(s.body().contains("thinking about it"), "reasoning is only for DeepSeek");
    }

    @Test
    void claudeAnswerWithToolUseIsParsed() {
        http.on("POST", "/v1/messages", 200, "{\"content\":[{\"type\":\"text\",\"text\":\"Looking.\"},{\"type\":\"tool_use\",\"id\":\"toolu_9\",\"name\":\"call_api\",\"input\":{\"path\":\"/x\"}}],"
                + "\"usage\":{\"input_tokens\":30,\"output_tokens\":12},\"stop_reason\":\"tool_use\",\"model\":\"claude-real\"}");
        Llm.Response r = claude.complete(config(ProviderId.ANTHROPIC, "https://anthropic.test"), conversation());
        assertEquals("Looking.", r.text());
        assertEquals(1, r.toolCalls().size());
        assertEquals("toolu_9", r.toolCalls().get(0).id());
        assertEquals("/x", r.toolCalls().get(0).input().path("path").asString());
        assertEquals(30, r.inputTokens());
        assertEquals("claude-real", r.model());
    }

    @Test
    void openAiRequestHasTheRightShape() {
        http.on("POST", "openai.test/v1/chat/completions", 200, "{\"choices\":[{\"message\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":1}}");
        openai.complete(config(ProviderId.OPENAI, "https://openai.test/v1"), conversation());
        FakeTransport.Sent s = http.sent.get(0);
        assertEquals("Bearer key-123456789", s.headers().get("Authorization"));
        JsonNode j = Js.parse(s.body());
        assertEquals(1024, j.path("max_completion_tokens").asInt());
        assertTrue(j.path("max_tokens").isMissingNode());
        JsonNode m = j.path("messages");
        assertEquals("system", m.get(0).path("role").asString());
        assertEquals("assistant", m.get(2).path("role").asString());
        assertEquals("call_1", m.get(2).path("tool_calls").get(0).path("id").asString());
        assertEquals("{\"path\":\"/wallet/balance\"}", m.get(2).path("tool_calls").get(0).path("function").path("arguments").asString());
        assertEquals("tool", m.get(3).path("role").asString());
        assertEquals("call_1", m.get(3).path("tool_call_id").asString());
        assertEquals("image_url", m.get(4).path("content").get(1).path("type").asString());
        assertTrue(m.get(4).path("content").get(1).path("image_url").path("url").asString().startsWith("data:image/png;base64,"));
        assertTrue(m.get(2).path("reasoning_content").isMissingNode());
        assertEquals("function", j.path("tools").get(0).path("type").asString());
    }

    @Test
    void deepSeekKeepsItsThinkingWithToolCallsAndCannotSeePictures() {
        http.on("POST", "deepseek.test/chat/completions", 200, "{\"choices\":[{\"message\":{\"content\":\"\",\"reasoning_content\":\"hmm\",\"tool_calls\":[{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"call_api\",\"arguments\":\"{\\\"path\\\":\\\"/y\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}");
        Llm.Response r = deepseek.complete(config(ProviderId.DEEPSEEK, "https://deepseek.test"), conversation());
        JsonNode j = Js.parse(http.sent.get(0).body());
        assertEquals(1024, j.path("max_tokens").asInt());
        assertEquals("thinking about it", j.path("messages").get(2).path("reasoning_content").asString());
        assertTrue(j.path("messages").get(4).path("content").isString());
        assertTrue(j.path("messages").get(4).path("content").asString().contains("cannot read images"));
        assertEquals("hmm", r.reasoning());
        assertEquals("c1", r.toolCalls().get(0).id());
        assertEquals("/y", r.toolCalls().get(0).input().path("path").asString());
    }

    @Test
    void badArgumentsFromTheModelBecomeAnEmptyObject() {
        http.on("POST", "/chat/completions", 200, "{\"choices\":[{\"message\":{\"tool_calls\":[{\"id\":\"c1\",\"function\":{\"name\":\"call_api\",\"arguments\":\"{oops\"}}]}}]}");
        Llm.Response r = openai.complete(config(ProviderId.OPENAI, "https://openai.test/v1"), conversation());
        assertTrue(r.toolCalls().get(0).input().isObject());
        assertEquals(0, r.toolCalls().get(0).input().size());
    }

    @Test
    void errorsAreMappedToWhatWentWrong() {
        http.on("POST", "claude.test", 401, "{\"error\":{\"message\":\"invalid x-api-key\"}}");
        LlmException e = assertThrows(LlmException.class, () -> claude.complete(config(ProviderId.ANTHROPIC, "https://claude.test"), conversation()));
        assertEquals(LlmException.Kind.AUTH, e.kind());
        assertTrue(e.getMessage().contains("refused the API key"), e.getMessage());
        assertTrue(e.getMessage().contains("invalid x-api-key"));
        assertFalse(e.getMessage().contains("key-123456789"), "the key is never echoed");
        assertTrue(e.worthTryingElsewhere());
    }

    @Test
    void aBadRequestIsNotWorthTryingElsewhere() {
        http.on("POST", "openai.test", 400, "{\"error\":{\"message\":\"messages: too long\"}}");
        LlmException e = assertThrows(LlmException.class, () -> openai.complete(config(ProviderId.OPENAI, "https://openai.test/v1"), conversation()));
        assertEquals(LlmException.Kind.BAD_REQUEST, e.kind());
        assertFalse(e.worthTryingElsewhere());
    }

    @Test
    void busyAnswersAreRetriedThenGiveUp() {
        http.on("POST", "openai.test", 429, "{\"error\":{\"message\":\"slow down\"}}");
        LlmException e = assertThrows(LlmException.class, () -> openai.complete(config(ProviderId.OPENAI, "https://openai.test/v1"), conversation()));
        assertEquals(LlmException.Kind.RATE_LIMIT, e.kind());
        assertEquals(3, http.sent.size());
    }

    @Test
    void aNetworkFailureBecomesANetworkError() {
        http.failWith(new IOException("connection reset"));
        LlmException e = assertThrows(LlmException.class, () -> claude.complete(config(ProviderId.ANTHROPIC, "https://claude.test"), conversation()));
        assertEquals(LlmException.Kind.NETWORK, e.kind());
        assertEquals(3, http.sent.size());
    }

    @Test
    void aRejectedTemperatureIsRetriedWithoutIt() {
        Llm.Config c = new Llm.Config(ProviderId.OPENAI, "key-123456789", "model-a", "https://openai.test/v1", 512, 0.2);
        http.on("POST", "openai.test", 400, "{\"error\":{\"message\":\"Unsupported value: temperature does not support 0.2\"}}");
        assertThrows(LlmException.class, () -> openai.complete(c, conversation()));
        assertEquals(2, http.sent.size());
        assertFalse(http.sent.get(1).body().contains("temperature"));
        assertTrue(http.sent.get(0).body().contains("temperature"));
    }

    @Test
    void modelListsAreReadAndFilteredForOpenAi() throws Exception {
        http.on("GET", "openai.test/v1/models", 200, "{\"data\":[{\"id\":\"gpt-6\"},{\"id\":\"text-embedding-9\"},{\"id\":\"o4-mini\"},{\"id\":\"whisper-2\"},{\"id\":\"chatgpt-x\"}]}");
        List<String> models = openai.models(config(ProviderId.OPENAI, "https://openai.test/v1"));
        assertEquals(List.of("gpt-6", "o4-mini", "chatgpt-x"), models);
        http.on("GET", "anthropic.test/v1/models", 200, "{\"data\":[{\"id\":\"claude-a\"},{\"id\":\"claude-b\"}]}");
        assertEquals(List.of("claude-a", "claude-b"), claude.models(config(ProviderId.ANTHROPIC, "https://anthropic.test")));
    }

    @Test
    void anEmptyAnswerIsAnError() {
        http.on("POST", "openai.test", 200, "{\"choices\":[]}");
        assertThrows(LlmException.class, () -> openai.complete(config(ProviderId.OPENAI, "https://openai.test/v1"), conversation()));
        assertNull(null);
    }

    @Test
    void providerNamesParse() {
        assertEquals(ProviderId.ANTHROPIC, ProviderId.parse("claude").orElseThrow());
        assertEquals(ProviderId.OPENAI, ProviderId.parse("ChatGPT").orElseThrow());
        assertEquals(ProviderId.DEEPSEEK, ProviderId.parse(" deepseek ").orElseThrow());
        assertTrue(ProviderId.parse("gemini").isEmpty());
    }
}
