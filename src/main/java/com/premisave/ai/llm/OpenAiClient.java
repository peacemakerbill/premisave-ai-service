package com.premisave.ai.llm;

import com.premisave.ai.util.Js;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * OpenAI (ChatGPT) and DeepSeek, which speak the same Chat Completions format. The two differ in small ways: OpenAI's newer
 * models take max_completion_tokens where DeepSeek takes max_tokens, and DeepSeek hands back its thinking, which it wants
 * returned with the tool calls that followed it. DeepSeek cannot read images.
 */
public class OpenAiClient implements LlmClient {

    private final ProviderId id;
    private final LlmHttp http;

    public OpenAiClient(ProviderId id, HttpTransport transport, long retryDelayMs) {
        if (id == ProviderId.ANTHROPIC) {
            throw new IllegalArgumentException("Claude has its own client");
        }
        this.id = id;
        this.http = new LlmHttp(transport, retryDelayMs);
    }

    @Override
    public ProviderId id() {
        return id;
    }

    private Map<String, String> headers(Llm.Config c) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + c.apiKey());
        h.put("content-type", "application/json");
        return h;
    }

    @Override
    public Llm.Response complete(Llm.Config c, Llm.Request r) {
        String url = c.baseUrl() + "/chat/completions";
        HttpTransport.Result res = http.send(id, "POST", url, headers(c), body(c, r, c.temperature()));
        if (c.temperature() != null && LlmHttp.complainsAboutTemperature(res.status(), res.body())) {
            res = http.send(id, "POST", url, headers(c), body(c, r, null));
        }
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id, res.status(), res.body());
        }
        return parse(res.body(), c.model());
    }

    @Override
    public Llm.Response stream(Llm.Config c, Llm.Request r, Llm.Sink sink) {
        String url = c.baseUrl() + "/chat/completions";
        Reader reader = new Reader(sink);
        HttpTransport.Result res = http.stream(id, "POST", url, headers(c), body(c, r, c.temperature(), true), reader::line);
        if (c.temperature() != null && LlmHttp.complainsAboutTemperature(res.status(), res.body())) {
            reader = new Reader(sink);
            res = http.stream(id, "POST", url, headers(c), body(c, r, null, true), reader::line);
        }
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id, res.status(), res.body());
        }
        return reader.finish(c.model());
    }

    String body(Llm.Config c, Llm.Request r, Double temperature) {
        return body(c, r, temperature, false);
    }

    String body(Llm.Config c, Llm.Request r, Double temperature, boolean stream) {
        ObjectNode root = Js.object();
        root.put("model", c.model());
        root.put(id == ProviderId.OPENAI ? "max_completion_tokens" : "max_tokens", c.maxTokens());
        if (temperature != null) {
            root.put("temperature", temperature);
        }
        if (stream) {
            root.put("stream", true);
            root.putObject("stream_options").put("include_usage", true);
        }
        if (!r.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");
            for (Llm.Tool t : r.tools()) {
                ObjectNode o = tools.addObject();
                o.put("type", "function");
                ObjectNode f = o.putObject("function");
                f.put("name", t.name());
                f.put("description", t.description());
                f.set("parameters", t.schema());
            }
        }
        ArrayNode messages = root.putArray("messages");
        if (r.system() != null && !r.system().isBlank()) {
            ObjectNode sys = messages.addObject();
            sys.put("role", "system");
            sys.put("content", r.system());
        }
        for (Llm.Message m : r.messages()) {
            switch (m.role()) {
                case "user" -> {
                    ObjectNode msg = messages.addObject();
                    msg.put("role", "user");
                    boolean canSeeImages = id == ProviderId.OPENAI && !m.images().isEmpty();
                    String text = m.text() == null ? "" : m.text();
                    if (id != ProviderId.OPENAI && !m.images().isEmpty()) {
                        text = text + "\n[" + m.images().size() + " image(s) attached. This provider cannot read images, so they were left out.]";
                    }
                    if (canSeeImages) {
                        ArrayNode parts = msg.putArray("content");
                        ObjectNode t = parts.addObject();
                        t.put("type", "text");
                        t.put("text", text.isBlank() ? "(see the attached image)" : text);
                        for (Llm.Image img : m.images()) {
                            ObjectNode p = parts.addObject();
                            p.put("type", "image_url");
                            p.putObject("image_url").put("url", "data:" + img.mediaType() + ";base64," + img.base64());
                        }
                    } else {
                        msg.put("content", text.isBlank() ? "(empty message)" : text);
                    }
                }
                case "assistant" -> {
                    ObjectNode msg = messages.addObject();
                    msg.put("role", "assistant");
                    if (m.text() == null || m.text().isBlank()) {
                        msg.putNull("content");
                    } else {
                        msg.put("content", m.text());
                    }
                    if (!m.toolCalls().isEmpty()) {
                        if (id == ProviderId.DEEPSEEK && m.reasoning() != null && !m.reasoning().isBlank()) {
                            msg.put("reasoning_content", m.reasoning());
                        }
                        ArrayNode calls = msg.putArray("tool_calls");
                        for (Llm.ToolCall call : m.toolCalls()) {
                            ObjectNode o = calls.addObject();
                            o.put("id", call.id());
                            o.put("type", "function");
                            ObjectNode f = o.putObject("function");
                            f.put("name", call.name());
                            f.put("arguments", Js.write(call.input() == null || !call.input().isObject() ? Js.object() : call.input()));
                        }
                    }
                }
                case "tool" -> {
                    for (Llm.ToolResult tr : m.toolResults()) {
                        ObjectNode msg = messages.addObject();
                        msg.put("role", "tool");
                        msg.put("tool_call_id", tr.callId());
                        msg.put("content", tr.content() == null || tr.content().isEmpty() ? "(no output)" : tr.content());
                    }
                }
                default -> throw new IllegalArgumentException("Unknown message role " + m.role());
            }
        }
        return Js.write(root);
    }

    Llm.Response parse(String body, String requestedModel) {
        JsonNode j = Js.parseOrNull(body);
        if (j == null || !j.path("choices").isArray() || j.path("choices").size() == 0) {
            throw new LlmException(LlmException.Kind.SERVER, id, 200, id.label() + " answered without a choice.");
        }
        JsonNode choice = j.path("choices").get(0);
        JsonNode message = choice.path("message");
        List<Llm.ToolCall> calls = new ArrayList<>();
        JsonNode toolCalls = message.path("tool_calls");
        if (toolCalls.isArray()) {
            for (int i = 0; i < toolCalls.size(); i++) {
                JsonNode call = toolCalls.get(i);
                JsonNode fn = call.path("function");
                JsonNode args = Js.parseOrNull(Js.str(fn, "arguments"));
                calls.add(new Llm.ToolCall(Js.str(call, "id"), Js.str(fn, "name"), args != null && args.isObject() ? args : Js.object()));
            }
        }
        JsonNode usage = j.path("usage");
        String model = Js.str(j, "model");
        String reasoning = Js.str(message, "reasoning_content");
        return new Llm.Response(Js.str(message, "content"), calls, Js.str(choice, "finish_reason"), Js.integer(usage, "prompt_tokens", 0),
                Js.integer(usage, "completion_tokens", 0), model.isEmpty() ? requestedModel : model, reasoning.isEmpty() ? null : reasoning);
    }

    /** Puts an answer together from the chunks of a stream, passing the words on as they come. */
    private final class Reader {

        private static final class Call {
            String id = "";
            String name = "";
            final StringBuilder args = new StringBuilder();
        }

        private final Llm.Sink sink;
        private final Sse sse = new Sse(this::chunk);
        private final StringBuilder text = new StringBuilder();
        private final StringBuilder reasoning = new StringBuilder();
        private final Map<Integer, Call> calls = new TreeMap<>();
        private String model = "";
        private String finish = "";
        private boolean done;
        private int input;
        private int output;

        Reader(Llm.Sink sink) {
            this.sink = sink;
        }

        void line(String line) {
            sse.line(line);
        }

        private void chunk(String data) {
            if ("[DONE]".equals(data)) {
                done = true;
                return;
            }
            JsonNode j = Js.parseOrNull(data);
            if (j == null) {
                return;
            }
            if (j.path("error").isObject()) {
                throw new LlmException(LlmException.Kind.SERVER, id, 0, id.label() + " had a problem. " + Js.str(j.path("error"), "message"));
            }
            String m = Js.str(j, "model");
            if (!m.isEmpty()) {
                model = m;
            }
            JsonNode usage = j.path("usage");
            if (usage.isObject()) {
                input = Js.integer(usage, "prompt_tokens", input);
                output = Js.integer(usage, "completion_tokens", output);
            }
            JsonNode choices = j.path("choices");
            if (!choices.isArray() || choices.size() == 0) {
                return;
            }
            JsonNode choice = choices.get(0);
            JsonNode delta = choice.path("delta");
            String words = Js.str(delta, "content");
            if (!words.isEmpty()) {
                text.append(words);
                sink.text(words);
            }
            reasoning.append(Js.str(delta, "reasoning_content"));
            JsonNode fragments = delta.path("tool_calls");
            if (fragments.isArray()) {
                for (int i = 0; i < fragments.size(); i++) {
                    JsonNode f = fragments.get(i);
                    int index = Js.integer(f, "index", -1);
                    String callId = Js.str(f, "id");
                    if (index < 0) {
                        // A server that leaves out the position: a new id starts a new call, anything else continues the last.
                        index = callId.isEmpty() && !calls.isEmpty() ? calls.size() - 1 : calls.size();
                    }
                    Call call = calls.computeIfAbsent(index, k -> new Call());
                    if (!callId.isEmpty()) {
                        call.id = callId;
                    }
                    JsonNode fn = f.path("function");
                    String name = Js.str(fn, "name");
                    if (!name.isEmpty()) {
                        call.name = name;
                    }
                    call.args.append(Js.str(fn, "arguments"));
                }
            }
            String reason = Js.str(choice, "finish_reason");
            if (!reason.isEmpty()) {
                finish = reason;
            }
        }

        Llm.Response finish(String requestedModel) {
            if (!sse.sawData()) {
                // Not a stream at all: a proxy or compatible server that answered in one piece.
                String whole = sse.other();
                if (!whole.isEmpty()) {
                    return parse(whole, requestedModel);
                }
                throw new LlmException(LlmException.Kind.NETWORK, id, 200, id.label() + " sent an empty answer.");
            }
            if (!done && finish.isEmpty()) {
                throw new LlmException(LlmException.Kind.NETWORK, id, 200, id.label() + " stopped answering part way.");
            }
            List<Llm.ToolCall> out = new ArrayList<>();
            for (Call call : calls.values()) {
                if (call.name.isEmpty()) {
                    continue;
                }
                JsonNode args = call.args.length() == 0 ? Js.object() : Js.parseOrNull(call.args.toString());
                out.add(new Llm.ToolCall(call.id, call.name, args != null && args.isObject() ? args : Js.object()));
            }
            return new Llm.Response(text.toString(), out, finish, input, output, model.isEmpty() ? requestedModel : model, reasoning.length() == 0 ? null : reasoning.toString());
        }
    }

    @Override
    public List<String> models(Llm.Config c) {
        HttpTransport.Result res = http.send(id, "GET", c.baseUrl() + "/models", headers(c), null);
        if (res.status() / 100 != 2) {
            throw LlmHttp.failure(id, res.status(), res.body());
        }
        List<String> out = new ArrayList<>();
        JsonNode data = Js.parse(res.body()).path("data");
        for (int i = 0; i < data.size(); i++) {
            String model = Js.str(data.get(i), "id");
            if (!model.isEmpty() && (id != ProviderId.OPENAI || chatModel(model))) {
                out.add(model);
            }
        }
        return out;
    }

    /** OpenAI lists embeddings, speech and image models too. Only the ones that chat are useful here. */
    static boolean chatModel(String model) {
        String m = model.toLowerCase(Locale.ROOT);
        for (String no : List.of("embedding", "whisper", "tts", "dall", "image", "audio", "realtime", "moderation", "transcribe", "search", "instruct", "codex")) {
            if (m.contains(no)) {
                return false;
            }
        }
        return m.startsWith("gpt") || m.startsWith("chatgpt") || m.matches("o\\d.*");
    }
}
