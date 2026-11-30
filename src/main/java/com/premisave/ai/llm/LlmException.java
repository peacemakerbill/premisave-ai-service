package com.premisave.ai.llm;

/** A provider could not answer. [kind] says why, so the router can decide whether another provider is worth trying. */
@SuppressWarnings("serial")
public class LlmException extends RuntimeException {

    public enum Kind { NO_KEY, AUTH, RATE_LIMIT, SERVER, NETWORK, BAD_REQUEST }

    private final Kind kind;
    private final ProviderId provider;
    private final int status;

    public LlmException(Kind kind, ProviderId provider, int status, String message) {
        super(message);
        this.kind = kind;
        this.provider = provider;
        this.status = status;
    }

    public Kind kind() {
        return kind;
    }

    public ProviderId provider() {
        return provider;
    }

    public int status() {
        return status;
    }

    /** True when another provider might succeed where this one did not. */
    public boolean worthTryingElsewhere() {
        return kind != Kind.BAD_REQUEST;
    }
}
