package com.premisave.ai.settings;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Everything an administrator can change from the app. Addresses of other services, JWT keys and database addresses stay in .env. */
@Component
public class SettingsCatalog {

    public static final String PROVIDER = "ai.provider";
    public static final String FALLBACK = "ai.fallback";
    public static final String ENABLED = "ai.enabled";
    public static final String MAX_STEPS = "ai.max-steps";
    public static final String MAX_TOKENS = "ai.max-tokens";
    public static final String TEMPERATURE = "ai.temperature";
    public static final String HISTORY = "ai.history-messages";
    public static final String CONFIRM_MODE = "ai.confirm-mode";
    public static final String INSTRUCTIONS = "ai.instructions";
    public static final String BLOCKED_PATHS = "ai.blocked-paths";
    public static final String RESULT_CHARS = "ai.result-max-chars";
    public static final String RATE_LIMIT = "ai.rate-limit-per-minute";
    public static final String TOOL_API = "ai.tool.call-api";
    public static final String TOOL_EMAIL = "ai.tool.send-email";
    public static final String TOOL_REPORTS = "ai.tool.reports";
    public static final String ALLOW_MONEY = "ai.allow-money";
    public static final String EMAIL_DOMAINS = "ai.email.allowed-domains";
    public static final String EMAIL_RECEIPTS = "ai.email.receipts";
    public static final String TIMEZONE = "ai.timezone";
    public static final String STREAM = "ai.stream";
    public static final String PARALLEL_TOOLS = "ai.parallel-tools";
    public static final String PROMPT_CACHE = "ai.prompt-cache";

    private final Map<String, SettingDef> defs = new LinkedHashMap<>();

    public SettingsCatalog() {
        String p = "Provider";
        add(SettingDef.choice(PROVIDER, "Active provider", p, "The company whose model answers. Claude, DeepSeek or OpenAI (ChatGPT).", "AI_PROVIDER", List.of("ANTHROPIC", "DEEPSEEK", "OPENAI")));
        add(SettingDef.flag(FALLBACK, "Use another provider when it fails", p, "When the active provider cannot answer (bad key, busy, down), try the other providers that have a key.", "AI_FALLBACK"));

        String a = "Claude (Anthropic)";
        add(SettingDef.secret("ai.anthropic.api-key", "Claude API key", a, "From console.anthropic.com. Saved encrypted.", "ANTHROPIC_API_KEY"));
        add(SettingDef.text("ai.anthropic.model", "Claude model", a, "For example claude-sonnet-5-5.", "ANTHROPIC_MODEL"));
        add(SettingDef.url("ai.anthropic.base-url", "Claude address", a, "Change only to use a proxy.", "ANTHROPIC_BASE_URL"));

        String d = "DeepSeek";
        add(SettingDef.secret("ai.deepseek.api-key", "DeepSeek API key", d, "From platform.deepseek.com. Saved encrypted.", "DEEPSEEK_API_KEY"));
        add(SettingDef.text("ai.deepseek.model", "DeepSeek model", d, "For example deepseek-v4-pro.", "DEEPSEEK_MODEL"));
        add(SettingDef.url("ai.deepseek.base-url", "DeepSeek address", d, "Change only to use a proxy.", "DEEPSEEK_BASE_URL"));

        String o = "OpenAI (ChatGPT)";
        add(SettingDef.secret("ai.openai.api-key", "OpenAI API key", o, "From platform.openai.com. Saved encrypted.", "OPENAI_API_KEY"));
        add(SettingDef.text("ai.openai.model", "OpenAI model", o, "For example gpt-6.2-sol.", "OPENAI_MODEL"));
        add(SettingDef.url("ai.openai.base-url", "OpenAI address", o, "Change to use Azure, a proxy or any OpenAI compatible server.", "OPENAI_BASE_URL"));

        String b = "Behaviour";
        add(SettingDef.flag(ENABLED, "Premisave AI", b, "Switch the whole agent on or off.", "AI_ENABLED"));
        add(SettingDef.choice(CONFIRM_MODE, "Ask before acting", b,
                "WRITES asks before anything that changes data. SENSITIVE asks only before money, deletes and emails. MONEY_ONLY asks only before money moves and emails go out. Money and emails always ask.",
                "AI_CONFIRM_MODE", List.of("WRITES", "SENSITIVE", "MONEY_ONLY")));
        add(SettingDef.longText(INSTRUCTIONS, "Extra instructions", b, "Added to the agent's instructions for everyone, for example house rules or the tone to use.", "AI_INSTRUCTIONS"));
        add(SettingDef.number(MAX_STEPS, "Steps per request", b, "The most model calls one request may make before the agent stops.", "AI_MAX_STEPS"));
        add(SettingDef.number(MAX_TOKENS, "Answer length (tokens)", b, "The longest single answer the model may write.", "AI_MAX_TOKENS"));
        add(SettingDef.text(TEMPERATURE, "Temperature", b, "Leave empty to use the provider's default. Some models reject a value.", "AI_TEMPERATURE"));
        add(SettingDef.number(HISTORY, "Messages remembered", b, "How many earlier messages of a chat the model sees.", "AI_HISTORY_MESSAGES"));
        add(SettingDef.number(RESULT_CHARS, "Largest tool answer (characters)", b, "Longer answers from a service are cut, and the agent is told to narrow its search.", "AI_RESULT_MAX_CHARS"));
        add(SettingDef.number(RATE_LIMIT, "Messages per person per minute", b, "0 means no limit.", "AI_RATE_LIMIT_PER_MINUTE"));
        add(SettingDef.text(TIMEZONE, "Default time zone", b, "Used for dates when the app does not send one, for example Africa/Nairobi.", "AI_TIMEZONE"));
        add(SettingDef.flag(STREAM, "Show answers as they are written", b, "The answer appears word by word instead of all at once, so it feels much faster. If a provider or proxy mishandles streaming, switch it off.", "AI_STREAM"));
        add(SettingDef.flag(PARALLEL_TOOLS, "Look things up at the same time", b, "When the agent asks for several lookups at once, run them together instead of one after the other. Only lookups that change nothing are run together.", "AI_PARALLEL_TOOLS"));
        add(SettingDef.flag(PROMPT_CACHE, "Reuse the instructions (Claude)", b, "Lets Claude keep the instructions, tools and chat so far between steps, which makes every step after the first faster and cheaper. Other providers do this on their own.", "AI_PROMPT_CACHE"));

        String t = "Tools and safety";
        add(SettingDef.flag(TOOL_API, "Call Premisave services", t, "Lets the agent search and call the endpoints of every service as the person.", "AI_TOOL_CALL_API"));
        add(SettingDef.flag(TOOL_EMAIL, "Send email", t, "Lets the agent send email, always after the person approves.", "AI_TOOL_SEND_EMAIL"));
        add(SettingDef.flag(TOOL_REPORTS, "Create reports", t, "Lets the agent write reports (CSV, HTML, Markdown, JSON) the person can download.", "AI_TOOL_REPORTS"));
        add(SettingDef.flag(ALLOW_MONEY, "Move money", t, "When off, the agent refuses every call that moves money, even with approval.", "AI_ALLOW_MONEY"));
        add(SettingDef.text(EMAIL_DOMAINS, "Allowed email domains", t, "Comma separated, for example premisave.com,gmail.com. Empty allows any address.", "AI_EMAIL_ALLOWED_DOMAINS"));
        add(SettingDef.flag(EMAIL_RECEIPTS, "Email receipts", t, "Sends the person an email record after the agent moves money, deletes something or changes data for them. Off by default.", "AI_EMAIL_RECEIPTS"));
        add(SettingDef.longText(BLOCKED_PATHS, "Blocked paths", t, "Paths the agent may never call, comma separated, with * and ** wildcards.", "AI_BLOCKED_PATHS"));
    }

    private void add(SettingDef def) {
        defs.put(def.key(), def);
    }

    public List<SettingDef> all() {
        return List.copyOf(defs.values());
    }

    public Optional<SettingDef> find(String key) {
        return Optional.ofNullable(defs.get(key));
    }
}
