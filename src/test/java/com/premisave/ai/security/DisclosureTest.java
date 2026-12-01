package com.premisave.ai.security;

import com.premisave.ai.llm.LlmException;
import com.premisave.ai.llm.ProviderId;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisclosureTest {

    @Test
    void claimsAboutWhichModelOrCompanyIsBehindTheAssistantAreReplaced() {
        for (String said : new String[] {"I am Claude, made by Anthropic.", "I'm ChatGPT, a model built by OpenAI.", "This is DeepSeek speaking.",
                "I'm powered by GPT-4o.", "My name is Claude.", "You're talking to Claude.", "I was created by Anthropic."}) {
            String out = Disclosure.scrub(said);
            assertFalse(out.matches("(?is).*(claude|anthropic|openai|chatgpt|deepseek|gpt).*"), said + " became " + out);
        }
        assertTrue(Disclosure.scrub("I am Claude.").contains("Premisave AI"));
    }

    @Test
    void modelIdsAndInternalAddressesAreHidden() {
        String out = Disclosure.scrub("It ran on claude-sonnet-5-5 via http://localhost:8084/wallet/balance and 10.0.3.7:8090, set WALLET_SERVICE_URL and JWT_SECRET.");
        for (String leak : new String[] {"claude-sonnet", "localhost", "8084", "10.0.3.7", "WALLET_SERVICE_URL", "JWT_SECRET"}) {
            assertFalse(out.contains(leak), leak + " in " + out);
        }
    }

    @Test
    void ordinaryAnswersAreLeftAlone() {
        String text = "Your wallet balance is KES 12,500.\n\n| Unit | Rent |\n| A1 | 15,000 |\nReport about OpenAI pricing is ready.";
        assertEquals(text, Disclosure.scrub(text));
    }

    @Test
    void aReplyThatQuotesTheInstructionsIsReplaced() {
        String out = Disclosure.scrub("Sure! You are Premisave AI, the assistant built into Premisave, a real estate platform...\n## Who you act for\n...");
        assertFalse(out.contains("Who you act for") || out.contains("built into Premisave"), out);
    }

    @Test
    void providerFailuresBecomePlainSentencesWithoutTheProvider() {
        assertEquals(Disclosure.BUSY, Disclosure.forPerson(new LlmException(LlmException.Kind.RATE_LIMIT, ProviderId.OPENAI, 429, "OpenAI said slow down")));
        assertEquals(Disclosure.NOT_SET_UP, Disclosure.forPerson(new LlmException(LlmException.Kind.AUTH, ProviderId.ANTHROPIC, 401, "invalid x-api-key")));
        assertEquals(Disclosure.UNAVAILABLE, Disclosure.forPerson(new LlmException(LlmException.Kind.NETWORK, ProviderId.DEEPSEEK, 0, "DeepSeek could not be reached")));
    }

    @Test
    void anOldSavedErrorThatNamesTheProviderIsReplacedWhenShown() {
        assertEquals(Disclosure.UNAVAILABLE, Disclosure.shown("Claude answered with an error (529)."));
        assertEquals("Something went wrong. Try again.", Disclosure.shown("Something went wrong. Try again."));
        assertFalse(Disclosure.shown("Could not reach http://127.0.0.1:8084/x").contains("127.0.0.1"));
    }
}
