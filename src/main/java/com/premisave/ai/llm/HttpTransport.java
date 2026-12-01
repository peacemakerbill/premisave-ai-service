package com.premisave.ai.llm;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Sends one HTTP request. A small seam so tests can stand in for the providers and the services. */
public interface HttpTransport {

    record Result(int status, String body, Map<String, List<String>> headers) {

        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    /** A body of null sends none. Any status is returned as a result; only a failure to talk at all throws. */
    Result send(String method, String url, Map<String, String> headers, String body, Duration timeout) throws IOException;

    /**
     * Like send, but a good answer (2xx) is handed to [onLine] one line at a time as it arrives, and the result's body is empty.
     * Any other status comes back whole with its body, as with send. The default reads the whole answer first and then splits it, so
     * a transport that cannot stream still works.
     */
    default Result stream(String method, String url, Map<String, String> headers, String body, Duration timeout, Consumer<String> onLine) throws IOException {
        Result r = send(method, url, headers, body, timeout);
        if (r.status() / 100 == 2 && r.body() != null) {
            r.body().lines().forEach(onLine);
            return new Result(r.status(), "", r.headers());
        }
        return r;
    }
}
