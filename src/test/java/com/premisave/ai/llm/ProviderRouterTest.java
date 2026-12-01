package com.premisave.ai.llm;

import com.premisave.ai.settings.SecretBox;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.support.InMemorySettingStore;
import com.premisave.ai.support.ScriptedLlm;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderRouterTest {

    private final MockEnvironment env = new MockEnvironment().withProperty("ai.provider", "ANTHROPIC").withProperty("ai.anthropic.api-key", "sk-ant-0000000001")
            .withProperty("ai.deepseek.api-key", "sk-ds-0000000002").withProperty("ai.openai.api-key", "")
            .withProperty("ai.anthropic.model", "claude-test").withProperty("ai.deepseek.model", "ds-test").withProperty("ai.openai.model", "gpt-test")
            .withProperty("ai.anthropic.base-url", "https://a.test/").withProperty("ai.max-tokens", "2048");
    private final SettingsService settings = new SettingsService(new InMemorySettingStore(), new SecretBox("k"), new SettingsCatalog(), env);
    private final ScriptedLlm claude = new ScriptedLlm(ProviderId.ANTHROPIC);
    private final ScriptedLlm deepseek = new ScriptedLlm(ProviderId.DEEPSEEK);
    private final ScriptedLlm openai = new ScriptedLlm(ProviderId.OPENAI);
    private final ProviderRouter router = new ProviderRouter(settings, List.of(claude, deepseek, openai));
    private final Llm.Request request = new Llm.Request("s", List.of(Llm.Message.user("hi", List.of())), List.of());

    @Test
    void theAdminChoiceDecidesWhoAnswers() {
        claude.say("from claude");
        deepseek.say("from deepseek");
        assertEquals("from claude", router.complete(request).response().text());
        settings.update(SettingsCatalog.PROVIDER, "DEEPSEEK", "admin");
        ProviderRouter.Routed r = router.complete(request);
        assertEquals(ProviderId.DEEPSEEK, r.provider());
        assertEquals("from deepseek", r.response().text());
    }

    @Test
    void theConfigCarriesTheModelKeyAndLimits() {
        Llm.Config c = router.config(ProviderId.ANTHROPIC);
        assertEquals("claude-test", c.model());
        assertEquals("sk-ant-0000000001", c.apiKey());
        assertEquals("https://a.test", c.baseUrl());
        assertEquals(2048, c.maxTokens());
    }

    @Test
    void withoutAKeyThereIsAClearError() {
        settings.update(SettingsCatalog.PROVIDER, "OPENAI", "admin");
        LlmException e = assertThrows(LlmException.class, () -> router.complete(request));
        assertEquals(LlmException.Kind.NO_KEY, e.kind());
        assertTrue(e.getMessage().contains("no API key"), e.getMessage());
    }

    @Test
    void fallbackTriesTheNextProviderThatHasAKey() {
        settings.update(SettingsCatalog.FALLBACK, "true", "admin");
        claude.fail(new LlmException(LlmException.Kind.SERVER, ProviderId.ANTHROPIC, 503, "down"));
        deepseek.say("saved by deepseek");
        ProviderRouter.Routed r = router.complete(request);
        assertEquals(ProviderId.DEEPSEEK, r.provider());
        assertEquals(List.of(ProviderId.ANTHROPIC, ProviderId.DEEPSEEK), router.order());
    }

    @Test
    void withoutFallbackAFailureIsReported() {
        claude.fail(new LlmException(LlmException.Kind.SERVER, ProviderId.ANTHROPIC, 503, "down"));
        deepseek.say("never asked");
        assertThrows(LlmException.class, () -> router.complete(request));
        assertEquals(0, deepseek.requests.size());
        assertEquals(List.of(ProviderId.ANTHROPIC), router.order());
    }

    @Test
    void aBadRequestIsNotPassedToAnotherProvider() {
        settings.update(SettingsCatalog.FALLBACK, "true", "admin");
        claude.fail(new LlmException(LlmException.Kind.BAD_REQUEST, ProviderId.ANTHROPIC, 400, "bad"));
        deepseek.say("never asked");
        assertThrows(LlmException.class, () -> router.complete(request));
        assertEquals(0, deepseek.requests.size());
    }

    @Test
    void configuredReflectsKeys() {
        assertTrue(router.configured(ProviderId.ANTHROPIC));
        assertFalse(router.configured(ProviderId.OPENAI));
    }

    // ---- streaming ----------------------------------------------------------------------------------------------------

    private static final class Words implements Llm.Sink {
        final StringBuilder text = new StringBuilder();
        int resets;

        @Override
        public void text(String delta) {
            text.append(delta);
        }

        @Override
        public void reset() {
            resets++;
            text.setLength(0);
        }
    }

    @Test
    void wordsReachTheSinkWhileTheModelWrites() {
        claude.say("Good morning, Alice");
        Words w = new Words();
        ProviderRouter.Routed r = router.complete(request, w);
        assertEquals("Good morning, Alice", w.text.toString());
        assertEquals("Good morning, Alice", r.response().text());
        assertEquals(List.of(true), claude.streamed);
    }

    @Test
    void theStreamSwitchTurnsItOff() {
        settings.update(SettingsCatalog.STREAM, "false", "admin");
        claude.say("whole answer");
        Words w = new Words();
        assertEquals("whole answer", router.complete(request, w).response().text());
        assertEquals("", w.text.toString());
        assertEquals(List.of(false), claude.streamed);
    }

    @Test
    void withoutASinkTheAnswerIsAskedForWhole() {
        claude.say("plain");
        router.complete(request);
        assertEquals(List.of(false), claude.streamed);
    }

    @Test
    void aStreamTheProviderRefusesIsAskedAgainWhole() {
        claude.fail(new LlmException(LlmException.Kind.BAD_REQUEST, ProviderId.ANTHROPIC, 400, "no streaming here")).say("second try works");
        Words w = new Words();
        assertEquals("second try works", router.complete(request, w).response().text());
        assertEquals(List.of(true, false), claude.streamed);
    }

    @Test
    void aStreamThatBreaksAfterWordsIsAskedAgainWholeAndTheWordsAreForgotten() {
        claude.partial("Half an ans", new LlmException(LlmException.Kind.NETWORK, ProviderId.ANTHROPIC, 0, "connection reset")).say("The whole answer");
        Words w = new Words();
        assertEquals("The whole answer", router.complete(request, w).response().text());
        assertEquals(1, w.resets);
        assertEquals("", w.text.toString());
        assertEquals(List.of(true, false), claude.streamed);
    }

    @Test
    void aProviderThatIsDownBeforeAnyWordsIsNotAskedTwice() {
        claude.fail(new LlmException(LlmException.Kind.NETWORK, ProviderId.ANTHROPIC, 0, "unreachable"));
        assertThrows(LlmException.class, () -> router.complete(request, new Words()));
        assertEquals(1, claude.requests.size());
    }

    @Test
    void anotherProviderTakingOverStartsTheWordsAgain() {
        settings.update(SettingsCatalog.FALLBACK, "true", "admin");
        claude.partial("Half", new LlmException(LlmException.Kind.SERVER, ProviderId.ANTHROPIC, 500, "broke"));
        deepseek.say("From DeepSeek");
        Words w = new Words();
        ProviderRouter.Routed r = router.complete(request, w);
        assertEquals(ProviderId.DEEPSEEK, r.provider());
        assertEquals(1, w.resets);
        assertEquals("From DeepSeek", w.text.toString());
    }

    @Test
    void aSinkThatStopsTheStreamIsNotTreatedAsAFailure() {
        claude.say("A long answer that nobody wants to wait for");
        Llm.Sink stopper = new Llm.Sink() {
            @Override
            public void text(String delta) {
                throw new Llm.Aborted();
            }
        };
        assertThrows(Llm.Aborted.class, () -> router.complete(request, stopper));
        assertEquals(1, claude.requests.size());
    }
}
