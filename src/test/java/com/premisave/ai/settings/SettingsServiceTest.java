package com.premisave.ai.settings;

import com.premisave.ai.support.InMemorySettingStore;
import com.premisave.ai.util.AiException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsServiceTest {

    private final InMemorySettingStore store = new InMemorySettingStore();
    private final MockEnvironment env = new MockEnvironment().withProperty("ai.provider", "ANTHROPIC").withProperty("ai.anthropic.api-key", "sk-ant-from-env-1234")
            .withProperty("ai.max-steps", "12").withProperty("ANTHROPIC_API_KEY", "sk-ant-from-env-1234").withProperty("AI_PROVIDER", "ANTHROPIC");
    private final SettingsService settings = new SettingsService(store, new SecretBox("enc-key"), new SettingsCatalog(), env);

    @Test
    void envIsTheDefault() {
        assertEquals("ANTHROPIC", settings.get(SettingsCatalog.PROVIDER));
        assertEquals("ENV", settings.source("ai.anthropic.api-key"));
        assertEquals(12, settings.integer(SettingsCatalog.MAX_STEPS, 3));
        assertEquals("", settings.get("ai.deepseek.api-key"));
        assertEquals("DEFAULT", settings.source("ai.deepseek.api-key"));
    }

    @Test
    void aSavedValueWinsAndResetGoesBackToEnv() {
        settings.update(SettingsCatalog.PROVIDER, "deepseek", "admin@x.test");
        assertEquals("DEEPSEEK", settings.get(SettingsCatalog.PROVIDER));
        assertEquals("DATABASE", settings.source(SettingsCatalog.PROVIDER));
        settings.reset(SettingsCatalog.PROVIDER, "admin@x.test");
        assertEquals("ANTHROPIC", settings.get(SettingsCatalog.PROVIDER));
        assertEquals("ENV", settings.source(SettingsCatalog.PROVIDER));
    }

    @Test
    void secretsAreEncryptedAtRestAndMaskedInTheView() {
        settings.update("ai.openai.api-key", "sk-proj-abcdefghijklmnop1234", "admin@x.test");
        String stored = store.rows.get("ai.openai.api-key").value;
        assertTrue(stored.startsWith("v1:"));
        assertFalse(stored.contains("abcdefgh"));
        assertEquals("sk-proj-abcdefghijklmnop1234", settings.get("ai.openai.api-key"));
        Map<String, Object> view = settings.viewOne("ai.openai.api-key");
        assertEquals("sk-p…1234", view.get("value"));
        assertEquals(Boolean.TRUE, view.get("hasValue"));
        assertFalse(view.toString().contains("abcdefgh"));
    }

    @Test
    void aKeyThatCannotBeReadAnymoreFallsBackToEnvAndWarns() {
        settings.update("ai.anthropic.api-key", "sk-ant-saved-key-9999", "admin@x.test");
        SettingsService other = new SettingsService(store, new SecretBox("a-different-key"), new SettingsCatalog(), env);
        assertEquals("sk-ant-from-env-1234", other.get("ai.anthropic.api-key"));
        assertNotNull(other.viewOne("ai.anthropic.api-key").get("warning"));
    }

    @Test
    void withoutAnEncryptionKeyASecretIsNeverSaved() {
        SettingsService noBox = new SettingsService(new InMemorySettingStore(), new SecretBox(""), new SettingsCatalog(), env);
        AiException e = assertThrows(AiException.class, () -> noBox.update("ai.openai.api-key", "sk-proj-abcdefghijklmnop1234", "a"));
        assertEquals(503, e.status());
    }

    @Test
    void valuesAreChecked() {
        assertThrows(AiException.class, () -> settings.update(SettingsCatalog.PROVIDER, "gemini", "a"));
        assertThrows(AiException.class, () -> settings.update(SettingsCatalog.MAX_STEPS, "many", "a"));
        assertThrows(AiException.class, () -> settings.update(SettingsCatalog.MAX_STEPS, "-1", "a"));
        assertThrows(AiException.class, () -> settings.update(SettingsCatalog.ENABLED, "maybe", "a"));
        assertThrows(AiException.class, () -> settings.update("ai.openai.base-url", "ftp://x", "a"));
        assertThrows(AiException.class, () -> settings.update("ai.openai.api-key", "short", "a"));
        assertThrows(AiException.class, () -> settings.update("ai.openai.api-key", "has space in the key 123", "a"));
        assertThrows(AiException.class, () -> settings.update(SettingsCatalog.TEMPERATURE, "5", "a"));
        assertThrows(AiException.class, () -> settings.update("ai.nope", "x", "a"));
        assertEquals("https://proxy.test/v1", settings.update("ai.openai.base-url", "https://proxy.test/v1/", "a").get("value"));
    }

    @Test
    void flagsDefaultToOnAndCanBeSwitchedOff() {
        assertTrue(settings.flag(SettingsCatalog.ENABLED));
        settings.update(SettingsCatalog.ENABLED, "FALSE", "a");
        assertFalse(settings.flag(SettingsCatalog.ENABLED));
        assertTrue(settings.flagOff(SettingsCatalog.ENABLED));
    }

    @Test
    void decimalsAndListsParse() {
        assertNull(settings.decimal(SettingsCatalog.TEMPERATURE));
        settings.update(SettingsCatalog.TEMPERATURE, "0.3", "a");
        assertEquals(0.3, settings.decimal(SettingsCatalog.TEMPERATURE));
        settings.update(SettingsCatalog.EMAIL_DOMAINS, "premisave.com, gmail.com\nexample.org", "a");
        assertEquals(3, settings.list(SettingsCatalog.EMAIL_DOMAINS).size());
    }

    @Test
    void secretBoxRoundTripsAndRefusesTampering() {
        SecretBox box = new SecretBox("material");
        String sealed = box.encrypt("hello");
        assertEquals("hello", box.decrypt(sealed));
        assertNull(box.decrypt(sealed.substring(0, sealed.length() - 4) + "AAAA"));
        assertNull(new SecretBox("other").decrypt(sealed));
        assertTrue(box.encrypt("hello").equals(sealed) == false, "each sealing uses a new nonce");
    }
}
