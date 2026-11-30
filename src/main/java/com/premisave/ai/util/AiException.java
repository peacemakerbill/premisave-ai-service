package com.premisave.ai.util;

/** An error with an HTTP status and a message that is safe to show the person. */
@SuppressWarnings("serial")
public class AiException extends RuntimeException {

    private final int status;
    private final String code;

    public AiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static AiException badRequest(String message) {
        return new AiException(400, "BAD_REQUEST", message);
    }

    public static AiException notFound(String message) {
        return new AiException(404, "NOT_FOUND", message);
    }

    public static AiException forbidden(String message) {
        return new AiException(403, "FORBIDDEN", message);
    }

    public static AiException conflict(String message) {
        return new AiException(409, "CONFLICT", message);
    }

    public static AiException unavailable(String code, String message) {
        return new AiException(503, code, message);
    }
}
