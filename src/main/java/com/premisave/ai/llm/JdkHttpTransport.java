package com.premisave.ai.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** The JDK's own HTTP client. */
public class JdkHttpTransport implements HttpTransport {

    /** One thread that watches every open stream, so a stream that goes silent is closed instead of holding a run for ever. */
    private static final ScheduledExecutorService WATCH = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "llm-stream-watch");
        t.setDaemon(true);
        return t;
    });

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final Duration idle;

    public JdkHttpTransport() {
        this(Duration.ofSeconds(90));
    }

    /** [idle] is how long a stream may send nothing, not even a keep-alive line, before it is closed. */
    public JdkHttpTransport(Duration idle) {
        this.idle = idle;
    }

    private HttpRequest request(String method, String url, Map<String, String> headers, String body, Duration timeout) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(timeout);
        headers.forEach(b::header);
        HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
        return b.method(method, publisher).build();
    }

    @Override
    public Result send(String method, String url, Map<String, String> headers, String body, Duration timeout) throws IOException {
        try {
            HttpResponse<String> r = client.send(request(method, url, headers, body, timeout), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Result(r.statusCode(), r.body(), r.headers().map());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + url, e);
        } catch (IllegalArgumentException e) {
            throw new IOException("Not a usable address: " + url, e);
        }
    }

    @Override
    public Result stream(String method, String url, Map<String, String> headers, String body, Duration timeout, Consumer<String> onLine) throws IOException {
        try {
            HttpResponse<InputStream> r = client.send(request(method, url, headers, body, timeout), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() / 100 != 2) {
                    return new Result(r.statusCode(), new String(in.readAllBytes(), StandardCharsets.UTF_8), r.headers().map());
                }
                Watchdog dog = new Watchdog(in, idle);
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        dog.seen();
                        onLine.accept(line);
                    }
                } catch (IOException e) {
                    if (dog.fired) {
                        throw new IOException("The answer stopped arriving for " + idle.toSeconds() + " seconds.", e);
                    }
                    throw e;
                } finally {
                    dog.stop();
                }
                return new Result(r.statusCode(), "", r.headers().map());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + url, e);
        } catch (IllegalArgumentException e) {
            throw new IOException("Not a usable address: " + url, e);
        }
    }

    /** Closes a stream that has sent nothing for too long. */
    private static final class Watchdog {

        private final InputStream in;
        private final long idleNanos;
        private final ScheduledFuture<?> task;
        private volatile long last = System.nanoTime();
        volatile boolean fired;

        Watchdog(InputStream in, Duration idle) {
            this.in = in;
            this.idleNanos = idle.toNanos();
            long period = Math.max(50, Math.min(5000, idle.toMillis() / 4));
            this.task = WATCH.scheduleAtFixedRate(this::check, period, period, TimeUnit.MILLISECONDS);
        }

        void seen() {
            last = System.nanoTime();
        }

        private void check() {
            if (System.nanoTime() - last > idleNanos) {
                fired = true;
                task.cancel(false);
                try {
                    in.close();
                } catch (IOException ignored) {
                    // closing is only to wake the reader
                }
            }
        }

        void stop() {
            task.cancel(false);
        }
    }
}
