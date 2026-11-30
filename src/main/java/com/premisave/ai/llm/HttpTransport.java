package com.premisave.ai.llm;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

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
}
