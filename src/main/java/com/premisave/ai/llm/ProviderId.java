package com.premisave.ai.llm;

import java.util.Locale;
import java.util.Optional;

/** The model companies the agent can use. */
public enum ProviderId {

    ANTHROPIC("Claude (Anthropic)", "anthropic"),
    DEEPSEEK("DeepSeek", "deepseek"),
    OPENAI("OpenAI (ChatGPT)", "openai");

    private final String label;
    private final String slug;

    ProviderId(String label, String slug) {
        this.label = label;
        this.slug = slug;
    }

    public String label() {
        return label;
    }

    /** The middle part of its setting keys, for example ai.{slug}.api-key. */
    public String slug() {
        return slug;
    }

    public String settingKey(String suffix) {
        return "ai." + slug + "." + suffix;
    }

    public static Optional<ProviderId> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String t = text.trim().toUpperCase(Locale.ROOT);
        if (t.equals("CLAUDE")) {
            return Optional.of(ANTHROPIC);
        }
        if (t.equals("CHATGPT") || t.equals("GPT")) {
            return Optional.of(OPENAI);
        }
        for (ProviderId p : values()) {
            if (p.name().equals(t)) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }
}
