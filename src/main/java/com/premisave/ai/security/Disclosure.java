package com.premisave.ai.security;

import com.premisave.ai.llm.LlmException;

import java.util.regex.Pattern;

/**
 * Keeps the inside of the service inside. People using Premisave AI should never learn which company's model answers, which
 * endpoints are called, which machines the services run on, or what the instructions say. The prompt tells the model the same;
 * this is the second lock for when the model forgets.
 */
public final class Disclosure {

    /** The text the app shows when the agent could not answer. Never the provider's own words. */
    public static final String UNAVAILABLE = "Premisave AI could not answer right now. Try again in a moment.";
    public static final String BUSY = "Premisave AI is busy right now. Try again in a minute.";
    public static final String NOT_SET_UP = "Premisave AI is not set up yet. Ask an administrator.";
    public static final String FAILED = "Something went wrong. Try again.";

    private static final String VENDORS = "Claude|Anthropic|ChatGPT|OpenAI|GPT-?\\d[\\w.-]*|GPT|DeepSeek|Deep Seek|Gemini|Llama|Mistral|Sonnet|Opus|Haiku|Fable|Mythos";

    /** I am Claude, made by Anthropic, I'm a GPT model, this is ChatGPT, built on DeepSeek. */
    private static final Pattern SELF = Pattern.compile(
            "(?i)\\b(i\\s+am|i['’]m|this\\s+is|my\\s+name\\s+is|you['’]re\\s+(talking|speaking|chatting)\\s+(to|with)|(i['’]m|i\\s+am|i\\s+was|it\\s+is|it['’]s|is|are|was)\\s+(a\\s+)?(large\\s+language\\s+model\\s+)?"
                    + "(made|built|created|developed|trained|powered|run|running|hosted)\\s+(by|on|using|with)|(made|built|created|developed|trained|powered)\\s+(by|with)|"
                    + "built\\s+(on|with)|running\\s+(on|as)|based\\s+on)\\s+(an?\\s+|the\\s+)?"
                    + "(" + VENDORS + ")\\b(\\s+(model|assistant|AI))?",
            Pattern.UNICODE_CASE);

    /** A model id such as claude-sonnet-5-5, deepseek-v4-pro or gpt-6.2-sol. */
    private static final Pattern MODEL_ID = Pattern.compile("(?i)\\b(claude|deepseek|gpt|o\\d|gemini|llama|mistral)[-_][a-z0-9][a-z0-9._-]{1,40}\\b");

    /** Internal addresses and setting names. */
    private static final Pattern INTERNAL_HOST = Pattern.compile(
            "(?i)\\b(https?://)?(localhost|127\\.\\d+\\.\\d+\\.\\d+|0\\.0\\.0\\.0|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|host\\.docker\\.internal|[a-z0-9-]+\\.(internal|local|svc|cluster\\.local))(:\\d{2,5})?(/[^\\s\"')]*)?");
    private static final Pattern ENV_NAME = Pattern.compile("\\b[A-Z][A-Z0-9]*(_[A-Z0-9]+)*_(URL|SECRET|KEY|PASSWORD|TOKEN|URI)\\b|\\b(JWT_SECRET|MONGODB_URI|AI_ENCRYPTION_KEY|DEVELOPER_JWT_SECRET)\\b");

    /** Where the model starts quoting its own instructions. */
    private static final Pattern PROMPT_LEAK = Pattern.compile("(?i)(you are premisave ai, the assistant built into|## who you act for|## how you work|## changes, money and email|## trust\\b|## privacy about how you work)");

    private Disclosure() {
    }

    /**
     * An answer of the agent, cleaned: secrets and internal addresses hidden, claims about which model or company is behind it replaced,
     * and a reply that starts to quote the instructions cut off. Ordinary text is untouched.
     */
    public static String scrub(String in) {
        if (in == null || in.isEmpty()) {
            return in;
        }
        String s = Redactor.text(in);
        if (PROMPT_LEAK.matcher(s).find()) {
            return "I can't share how I work inside. Tell me what you need done and I will help.";
        }
        s = SELF.matcher(s).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(selfReplacement(m.group())));
        s = MODEL_ID.matcher(s).replaceAll("the assistant");
        s = INTERNAL_HOST.matcher(s).replaceAll("an internal address");
        s = ENV_NAME.matcher(s).replaceAll("a setting");
        return s;
    }

    private static String selfReplacement(String claim) {
        String lower = claim.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("i am") || lower.startsWith("i'm") || lower.startsWith("i\u2019m")) {
            return "I am Premisave AI";
        }
        if (lower.startsWith("this is")) {
            return "This is Premisave AI";
        }
        if (lower.startsWith("my name is")) {
            return "My name is Premisave AI";
        }
        if (lower.startsWith("you")) {
            return "You are talking to Premisave AI";
        }
        return "built by Premisave";
    }

    private static final Pattern VENDOR_WORD = Pattern.compile("(?i)\\b(" + VENDORS + ")\\b");

    /**
     * An error text on its way to the app. The messages the service writes now are already plain; this also cleans ones saved earlier, which
     * named the provider, an address or a setting.
     */
    public static String shown(String in) {
        if (in == null || in.isBlank()) {
            return in;
        }
        String s = Redactor.text(in);
        s = MODEL_ID.matcher(s).replaceAll("the assistant");
        s = INTERNAL_HOST.matcher(s).replaceAll("an internal address");
        s = ENV_NAME.matcher(s).replaceAll("a setting");
        if (VENDOR_WORD.matcher(s).find()) {
            return UNAVAILABLE;
        }
        return s;
    }

    /** What a person is told when the model provider failed. The real reason stays in the log. */
    public static String forPerson(LlmException e) {
        return switch (e.kind()) {
            case NO_KEY, AUTH -> NOT_SET_UP;
            case RATE_LIMIT -> BUSY;
            default -> UNAVAILABLE;
        };
    }
}
