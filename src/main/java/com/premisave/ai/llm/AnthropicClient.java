package com.premisave.ai.llm;

import com.premisave.ai.util.Js;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Claude, through the Messages API. */
@Component
public class AnthropicClient implements LlmClient {

    private static final String VERSION = "2023-06-01";

    private final LlmHttp http;

    @Autowired
    AnthropicClient(HttpTransport transport) {
        this(transport, 700);
    }

    public AnthropicClient(HttpTransport transport, long retryDelayMs) {
        this.http = new LlmHttp(transport, retryDelayMs);
    }

    @Override
    public ProviderId id() {
        return ProviderId.ANTHROPIC;
    }

    private Map<String, String> headers(Llm.Config c) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-api-key", c.apiKey());
        h.put("anthropic-version", VERSION);
        h.put("content-type", "application/json");
        return h;
    }

    @Override
    public Llm.Response complete(Llm.Config c, Llm.Request r) {
        String url = c.baseUrl() + "/v1/messages";
        HttpTransport.Result res = http.send(id(), "POST", url, headers(c), body(c, r, c.temperature()));
        if (c.temperature() != null && LlmHttp.complainsAboutTemperature(res.status(), res.body())) {
            res = http.send(id(), "POST", url, headers(c), body(c, r, null));
        }
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id(), res.status(), res.body());
        }
        return parse(res.body(), c.model());
    }

    @Override
    public Llm.Response stream(Llm.Config c, Llm.Request r, Llm.Sink sink) {
        String url = c.baseUrl() + "/v1/messages";
        Reader reader = new Reader(sink);
        HttpTransport.Result res = http.stream(id(), "POST", url, headers(c), body(c, r, c.temperature(), true), reader::line);
        if (c.temperature() != null && LlmHttp.complainsAboutTemperature(res.status(), res.body())) {
            reader = new Reader(sink);
            res = http.stream(id(), "POST", url, headers(c), body(c, r, null, true), reader::line);
        }
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id(), res.status(), res.body());
        }
        return reader.finish(c.model());
    }

    String body(Llm.Config c, Llm.Request r, Double temperature) {
        return body(c, r, temperature, false);
    }

    String body(Llm.Config c, Llm.Request r, Double temperature, boolean stream) {
        ObjectNode root = Js.object();
        root.put("model", c.model());
        root.put("max_tokens", c.maxTokens());
        if (temperature != null) {
            root.put("temperature", temperature);
        }
        if (stream) {
            root.put("stream", true);
        }
        if (r.system() != null && !r.system().isBlank()) {
            if (r.cache()) {
                // The instructions are one block that stays the same and one that holds the clock. The break after the first lets
                // Claude reuse the tools and instructions on every call, and the clock never spoils it.
                ArrayNode system = root.putArray("system");
                int at = r.system().indexOf(Llm.VOLATILE);
                String stable = at < 0 ? r.system() : r.system().substring(0, at);
                ObjectNode first = system.addObject();
                first.put("type", "text");
                first.put("text", stable);
                first.putObject("cache_control").put("type", "ephemeral");
                if (at >= 0 && !r.system().substring(at).isBlank()) {
                    ObjectNode second = system.addObject();
                    second.put("type", "text");
                    second.put("text", r.system().substring(at).stripLeading());
                }
            } else {
                root.put("system", r.system());
            }
        }
        if (!r.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");
            for (Llm.Tool t : r.tools()) {
                ObjectNode o = tools.addObject();
                o.put("name", t.name());
                o.put("description", t.description());
                o.set("input_schema", t.schema());
            }
        }
        ArrayNode messages = root.putArray("messages");
        for (Llm.Message m : r.messages()) {
            switch (m.role()) {
                case "user" -> {
                    ArrayNode content = Js.array();
                    for (Llm.Image img : m.images()) {
                        ObjectNode block = content.addObject();
                        block.put("type", "image");
                        ObjectNode src = block.putObject("source");
                        src.put("type", "base64");
                        src.put("media_type", img.mediaType());
                        src.put("data", img.base64());
                    }
                    String text = m.text() == null || m.text().isBlank() ? (m.images().isEmpty() ? "(empty message)" : "") : m.text();
                    if (!text.isEmpty()) {
                        ObjectNode block = content.addObject();
                        block.put("type", "text");
                        block.put("text", text);
                    }
                    ObjectNode msg = messages.addObject();
                    msg.put("role", "user");
                    msg.set("content", content);
                }
                case "assistant" -> {
                    ArrayNode content = Js.array();
                    if (m.text() != null && !m.text().isBlank()) {
                        ObjectNode block = content.addObject();
                        block.put("type", "text");
                        block.put("text", m.text());
                    }
                    for (Llm.ToolCall call : m.toolCalls()) {
                        ObjectNode block = content.addObject();
                        block.put("type", "tool_use");
                        block.put("id", call.id());
                        block.put("name", call.name());
                        block.set("input", call.input() == null || !call.input().isObject() ? Js.object() : call.input());
                    }
                    if (content.size() == 0) {
                        continue;
                    }
                    ObjectNode msg = messages.addObject();
                    msg.put("role", "assistant");
                    msg.set("content", content);
                }
                case "tool" -> {
                    ArrayNode content = Js.array();
                    for (Llm.ToolResult tr : m.toolResults()) {
                        ObjectNode block = content.addObject();
                        block.put("type", "tool_result");
                        block.put("tool_use_id", tr.callId());
                        block.put("content", tr.content() == null || tr.content().isEmpty() ? "(no output)" : tr.content());
                        if (tr.error()) {
                            block.put("is_error", true);
                        }
                    }
                    ObjectNode msg = messages.addObject();
                    msg.put("role", "user");
                    msg.set("content", content);
                }
                default -> throw new IllegalArgumentException("Unknown message role " + m.role());
            }
        }
        if (r.cache() && messages.size() > 0) {
            // A second break at the end of the chat, so what was already said is reused by the next step of the same request.
            JsonNode content = messages.get(messages.size() - 1).path("content");
            if (content.isArray() && content.size() > 0 && content.get(content.size() - 1) instanceof ObjectNode last) {
                last.putObject("cache_control").put("type", "ephemeral");
            }
        }
        return Js.write(root);
    }

    Llm.Response parse(String body, String requestedModel) {
        JsonNode j = Js.parseOrNull(body);
        if (j == null) {
            throw new LlmException(LlmException.Kind.SERVER, id(), 200, "Claude answered with something that is not JSON.");
        }
        StringBuilder text = new StringBuilder();
        List<Llm.ToolCall> calls = new ArrayList<>();
        JsonNode content = j.path("content");
        if (content.isArray()) {
            for (int i = 0; i < content.size(); i++) {
                JsonNode block = content.get(i);
                String type = Js.str(block, "type");
                if ("text".equals(type)) {
                    text.append(Js.str(block, "text"));
                } else if ("tool_use".equals(type)) {
                    JsonNode input = block.path("input");
                    calls.add(new Llm.ToolCall(Js.str(block, "id"), Js.str(block, "name"), input.isObject() ? input : Js.object()));
                }
            }
        }
        JsonNode usage = j.path("usage");
        String model = Js.str(j, "model");
        return new Llm.Response(text.toString(), calls, Js.str(j, "stop_reason"), inputTokens(usage), Js.integer(usage, "output_tokens", 0),
                model.isEmpty() ? requestedModel : model, null);
    }

    /** What the request read, whether Claude had to read it fresh or took it from its cache. */
    private static int inputTokens(JsonNode usage) {
        return Js.integer(usage, "input_tokens", 0) + Js.integer(usage, "cache_read_input_tokens", 0) + Js.integer(usage, "cache_creation_input_tokens", 0);
    }

    /** Puts an answer together from the events of a stream, passing the words on as they come. */
    private final class Reader {

        private final Llm.Sink sink;
        private final Sse sse = new Sse(this::event);
        private final StringBuilder text = new StringBuilder();
        private final Map<Integer, Block> blocks = new TreeMap<>();
        private String model = "";
        private String stopReason = "";
        private boolean stopped;
        private int input;
        private int cacheRead;
        private int cacheWrite;
        private int output;

        Reader(Llm.Sink sink) {
            this.sink = sink;
        }

        private static final class Block {
            final String type;
            final String id;
            final String name;
            final StringBuilder json = new StringBuilder();

            Block(String type, String id, String name) {
                this.type = type;
                this.id = id;
                this.name = name;
            }
        }

        void line(String line) {
            sse.line(line);
        }

        private void words(String delta) {
            if (delta == null || delta.isEmpty()) {
                return;
            }
            text.append(delta);
            sink.text(delta);
        }

        private void usage(JsonNode u) {
            if (u.has("input_tokens")) {
                input = Js.integer(u, "input_tokens", input);
            }
            if (u.has("cache_read_input_tokens")) {
                cacheRead = Js.integer(u, "cache_read_input_tokens", cacheRead);
            }
            if (u.has("cache_creation_input_tokens")) {
                cacheWrite = Js.integer(u, "cache_creation_input_tokens", cacheWrite);
            }
            if (u.has("output_tokens")) {
                output = Js.integer(u, "output_tokens", output);
            }
        }

        private void event(String data) {
            JsonNode j = Js.parseOrNull(data);
            if (j == null) {
                return;
            }
            switch (Js.str(j, "type")) {
                case "message_start" -> {
                    JsonNode message = j.path("message");
                    model = Js.str(message, "model");
                    usage(message.path("usage"));
                }
                case "content_block_start" -> {
                    JsonNode block = j.path("content_block");
                    blocks.put(Js.integer(j, "index", blocks.size()), new Block(Js.str(block, "type"), Js.str(block, "id"), Js.str(block, "name")));
                    if ("text".equals(Js.str(block, "type"))) {
                        words(Js.str(block, "text"));
                    }
                }
                case "content_block_delta" -> {
                    JsonNode delta = j.path("delta");
                    switch (Js.str(delta, "type")) {
                        case "text_delta" -> words(Js.str(delta, "text"));
                        case "input_json_delta" -> {
                            Block b = blocks.get(Js.integer(j, "index", -1));
                            if (b != null) {
                                b.json.append(Js.str(delta, "partial_json"));
                            }
                        }
                        default -> {
                            // thinking and other kinds are not shown
                        }
                    }
                }
                case "message_delta" -> {
                    String reason = Js.str(j.path("delta"), "stop_reason");
                    if (!reason.isEmpty()) {
                        stopReason = reason;
                    }
                    usage(j.path("usage"));
                }
                case "message_stop" -> stopped = true;
                case "error" -> {
                    JsonNode error = j.path("error");
                    String type = Js.str(error, "type");
                    String message = Js.str(error, "message");
                    boolean busy = "overloaded_error".equals(type) || "rate_limit_error".equals(type);
                    throw new LlmException(busy ? LlmException.Kind.RATE_LIMIT : LlmException.Kind.SERVER, id(), 0,
                            id().label() + (busy ? " is busy. " : " had a problem. ") + message);
                }
                default -> {
                    // ping and anything new
                }
            }
        }

        Llm.Response finish(String requestedModel) {
            if (!sse.sawData()) {
                // Not a stream at all: a proxy that answered in one piece.
                String whole = sse.other();
                if (!whole.isEmpty()) {
                    return parse(whole, requestedModel);
                }
                throw new LlmException(LlmException.Kind.NETWORK, id(), 200, id().label() + " sent an empty answer.");
            }
            if (!stopped && stopReason.isEmpty()) {
                throw new LlmException(LlmException.Kind.NETWORK, id(), 200, id().label() + " stopped answering part way.");
            }
            List<Llm.ToolCall> calls = new ArrayList<>();
            for (Block b : blocks.values()) {
                if ("tool_use".equals(b.type)) {
                    JsonNode input = b.json.length() == 0 ? Js.object() : Js.parseOrNull(b.json.toString());
                    calls.add(new Llm.ToolCall(b.id, b.name, input != null && input.isObject() ? input : Js.object()));
                }
            }
            return new Llm.Response(text.toString(), calls, stopReason, input + cacheRead + cacheWrite, output, model.isEmpty() ? requestedModel : model, null);
        }
    }

    @Override
    public List<String> models(Llm.Config c) {
        HttpTransport.Result res = http.send(id(), "GET", c.baseUrl() + "/v1/models?limit=100", headers(c), null);
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id(), res.status(), res.body());
        }
        List<String> out = new ArrayList<>();
        JsonNode data = Js.parse(res.body()).path("data");
        for (int i = 0; i < data.size(); i++) {
            String id = Js.str(data.get(i), "id");
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }
}
