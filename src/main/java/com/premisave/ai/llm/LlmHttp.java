package com.premisave.ai.llm;

import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** What both provider clients do the same way: send with a few retries, and turn a failure into an LlmException. */
final class LlmHttp {

    private static final Duration TIMEOUT = Duration.ofSeconds(180);

    private final HttpTransport transport;
    private final long retryDelayMs;

    LlmHttp(HttpTransport transport, long retryDelayMs) {
        this.transport = transport;
        this.retryDelayMs = retryDelayMs;
    }

    /** Busy and server errors are tried again twice, waiting longer each time. Anything else comes straight back. */
    HttpTransport.Result send(ProviderId id, String method, String url, Map<String, String> headers, String body) {
        IOException lastNetwork = null;
        HttpTransport.Result last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                last = transport.send(method, url, headers, body, TIMEOUT);
                lastNetwork = null;
                int s = last.status();
                boolean retry = s == 429 || s == 500 || s == 502 || s == 503 || s == 504 || s == 529;
                if (!retry || attempt == 3) {
                    return last;
                }
                pause(last, attempt);
            } catch (IOException e) {
                lastNetwork = e;
                if (attempt == 3) {
                    break;
                }
                pause(null, attempt);
            }
        }
        if (lastNetwork != null) {
            throw new LlmException(LlmException.Kind.NETWORK, id, 0, id.label() + " could not be reached: " + Text.clip(lastNetwork.getMessage(), 200));
        }
        return last;
    }

    /**
     * Like send, but a good answer is handed to [onLine] as it arrives. Busy and server errors are tried again like in send, which is
     * safe because nothing has been handed on yet. Once a line has been handed on, a failure cannot be tried again without the
     * words coming twice, so it is thrown for the caller to deal with.
     */
    HttpTransport.Result stream(ProviderId id, String method, String url, Map<String, String> headers, String body, Consumer<String> onLine) {
        IOException lastNetwork = null;
        HttpTransport.Result last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            int[] handed = {0};
            try {
                last = transport.stream(method, url, headers, body, TIMEOUT, line -> {
                    handed[0]++;
                    onLine.accept(line);
                });
                lastNetwork = null;
                int s = last.status();
                boolean retry = s == 429 || s == 500 || s == 502 || s == 503 || s == 504 || s == 529;
                if (!retry || attempt == 3) {
                    return last;
                }
                pause(last, attempt);
            } catch (IOException e) {
                if (handed[0] > 0) {
                    throw new LlmException(LlmException.Kind.NETWORK, id, 0, id.label() + " stopped answering part way: " + Text.clip(e.getMessage(), 200));
                }
                lastNetwork = e;
                if (attempt == 3) {
                    break;
                }
                pause(null, attempt);
            }
        }
        if (lastNetwork != null) {
            throw new LlmException(LlmException.Kind.NETWORK, id, 0, id.label() + " could not be reached: " + Text.clip(lastNetwork.getMessage(), 200));
        }
        return last;
    }

    private void pause(HttpTransport.Result result, int attempt) {
        long ms = retryDelayMs * attempt;
        if (result != null) {
            String after = result.header("retry-after");
            if (after != null) {
                try {
                    ms = Math.min(5000, Long.parseLong(after.trim()) * 1000L);
                } catch (NumberFormatException ignored) {
                    // keep the default wait
                }
            }
        }
        if (ms > 0) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The message a provider put in an error body, or the start of the body. */
    static String errorMessage(String body) {
        JsonNode j = Js.parseOrNull(body);
        if (j != null) {
            String m = Js.str(j.path("error"), "message");
            if (m.isEmpty()) {
                m = Js.str(j, "message");
            }
            if (m.isEmpty() && j.path("error").isString()) {
                m = Js.str(j.path("error"));
            }
            if (!m.isEmpty()) {
                return m;
            }
        }
        return Text.clip(body == null ? "" : body.trim(), 300);
    }

    static LlmException failure(ProviderId id, int status, String body) {
        String message = errorMessage(body);
        LlmException.Kind kind;
        String lower = message.toLowerCase(Locale.ROOT);
        if (status == 401 || status == 403) {
            kind = LlmException.Kind.AUTH;
            message = id.label() + " refused the API key (" + status + "). " + message;
        } else if (status == 429) {
            kind = LlmException.Kind.RATE_LIMIT;
            message = id.label() + " is busy or the key is out of quota. " + message;
        } else if (status >= 500) {
            kind = LlmException.Kind.SERVER;
            message = id.label() + " had a problem (" + status + "). " + message;
        } else if (status == 402 || lower.contains("insufficient") || lower.contains("billing") || lower.contains("credit balance")) {
            kind = LlmException.Kind.AUTH;
            message = id.label() + " says the account has no credit. " + message;
        } else {
            kind = LlmException.Kind.BAD_REQUEST;
            message = id.label() + " did not accept the request (" + status + "). " + message;
        }
        return new LlmException(kind, id, status, message);
    }

    /** True when a 400 complained about the temperature, so the request can be sent again without it. */
    static boolean complainsAboutTemperature(int status, String body) {
        return status == 400 && errorMessage(body).toLowerCase(Locale.ROOT).contains("temperature");
    }
}
