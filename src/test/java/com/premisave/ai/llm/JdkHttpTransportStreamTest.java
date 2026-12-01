package com.premisave.ai.llm;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real HTTP client against a real local server, because that is the only way to know lines arrive while the server is still writing. */
class JdkHttpTransportStreamTest {

    private interface Script {
        void play(OutputStream out) throws Exception;
    }

    private static HttpServer server(int status, Script script) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", ex -> {
            ex.sendResponseHeaders(status, 0);
            try (OutputStream out = ex.getResponseBody()) {
                script.play(out);
            } catch (Exception ignored) {
                // the client may hang up on purpose
            } finally {
                ex.close();
            }
        });
        s.start();
        return s;
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static String url(HttpServer s) {
        return "http://127.0.0.1:" + s.getAddress().getPort() + "/stream";
    }

    @Test
    void linesArriveWhileTheServerIsStillWriting() throws Exception {
        HttpServer s = server(200, out -> {
            write(out, "data: one\n\n");
            Thread.sleep(600);
            write(out, "data: two\n\n");
        });
        try {
            List<String> lines = new ArrayList<>();
            List<Long> at = new ArrayList<>();
            HttpTransport.Result r = new JdkHttpTransport().stream("POST", url(s), Map.of("content-type", "application/json"), "{}", Duration.ofSeconds(10), line -> {
                lines.add(line);
                at.add(System.nanoTime());
            });
            assertEquals(200, r.status());
            assertEquals("", r.body());
            assertEquals(List.of("data: one", "", "data: two", ""), lines);
            long gapMs = (at.get(2) - at.get(0)) / 1_000_000;
            assertTrue(gapMs >= 400, "the first line came " + gapMs + " ms before the third, so it was not held back until the end");
        } finally {
            s.stop(0);
        }
    }

    @Test
    void aRefusalComesBackWholeAndNothingIsStreamed() throws Exception {
        HttpServer s = server(401, out -> write(out, "{\"error\":{\"message\":\"bad key\"}}"));
        try {
            List<String> lines = new ArrayList<>();
            HttpTransport.Result r = new JdkHttpTransport().stream("POST", url(s), Map.of(), "{}", Duration.ofSeconds(10), lines::add);
            assertEquals(401, r.status());
            assertTrue(r.body().contains("bad key"));
            assertTrue(lines.isEmpty());
        } finally {
            s.stop(0);
        }
    }

    @Test
    void aStreamThatGoesSilentIsClosed() throws Exception {
        HttpServer s = server(200, out -> {
            write(out, "data: one\n\n");
            Thread.sleep(5000);
        });
        try {
            JdkHttpTransport t = new JdkHttpTransport(Duration.ofMillis(400));
            long started = System.nanoTime();
            IOException e = assertThrows(IOException.class, () -> t.stream("POST", url(s), Map.of(), "{}", Duration.ofSeconds(10), line -> { }));
            long tookMs = (System.nanoTime() - started) / 1_000_000;
            assertTrue(tookMs < 4000, "closed after " + tookMs + " ms");
            assertTrue(e.getMessage().contains("stopped arriving"), e.getMessage());
        } finally {
            s.stop(0);
        }
    }

    @Test
    void aReaderThatStopsEarlyEndsTheStream() throws Exception {
        HttpServer s = server(200, out -> {
            for (int i = 0; i < 50; i++) {
                write(out, "data: " + i + "\n\n");
                Thread.sleep(50);
            }
        });
        try {
            List<String> lines = new ArrayList<>();
            assertThrows(Llm.Aborted.class, () -> new JdkHttpTransport().stream("POST", url(s), Map.of(), "{}", Duration.ofSeconds(10), line -> {
                lines.add(line);
                if (lines.size() >= 3) {
                    throw new Llm.Aborted();
                }
            }));
            assertEquals(3, lines.size());
        } finally {
            s.stop(0);
        }
    }

    @Test
    void aStreamThatDiesAfterLinesWereHandedOnIsNotSentAgain() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        int[] calls = {0};
        s.createContext("/", ex -> {
            calls[0]++;
            ex.sendResponseHeaders(200, 1000);
            OutputStream out = ex.getResponseBody();
            write(out, "data: partial\n\n");
            ex.close();
        });
        s.start();
        try {
            LlmHttp http = new LlmHttp(new JdkHttpTransport(), 0);
            List<String> lines = new ArrayList<>();
            LlmException e = assertThrows(LlmException.class, () -> http.stream(ProviderId.ANTHROPIC, "POST", url(s), Map.of(), "{}", lines::add));
            assertEquals(LlmException.Kind.NETWORK, e.kind());
            assertEquals(1, calls[0], "asking again would have repeated the words");
            assertTrue(lines.contains("data: partial"));
        } finally {
            s.stop(0);
        }
    }
}
