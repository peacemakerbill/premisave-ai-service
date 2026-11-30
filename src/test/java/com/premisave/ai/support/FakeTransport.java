package com.premisave.ai.support;

import com.premisave.ai.llm.HttpTransport;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Stands in for the network: answers by method and a piece of the address, and remembers every request. */
public class FakeTransport implements HttpTransport {

    public record Sent(String method, String url, Map<String, String> headers, String body) {
    }

    private record Rule(String method, String contains, int status, String body) {
    }

    public final List<Sent> sent = Collections.synchronizedList(new ArrayList<>());
    private final List<Rule> rules = new ArrayList<>();
    private IOException failure;

    public FakeTransport on(String method, String urlContains, int status, String body) {
        rules.add(new Rule(method, urlContains, status, body));
        return this;
    }

    public FakeTransport failWith(IOException e) {
        this.failure = e;
        return this;
    }

    @Override
    public Result send(String method, String url, Map<String, String> headers, String body, Duration timeout) throws IOException {
        sent.add(new Sent(method, url, headers, body));
        if (failure != null) {
            throw failure;
        }
        for (Rule r : rules) {
            if (r.method.equals(method) && url.contains(r.contains)) {
                return new Result(r.status, r.body, Map.of("Content-Type", List.of("application/json")));
            }
        }
        return new Result(404, "{\"message\":\"nothing set up for " + method + " " + url + "\"}", Map.of());
    }

    public long count(String method, String urlContains) {
        synchronized (sent) {
            return sent.stream().filter(s -> s.method().equals(method) && s.url().contains(urlContains)).count();
        }
    }
}
