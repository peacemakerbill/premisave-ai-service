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
import java.util.Locale;
import java.util.Map;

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

    String body(Llm.Config c, Llm.Request r, Double temperature) {
        ObjectNode root = Js.object();
        root.put("model", c.model());
        root.put(id == ProviderId.OPENAI ? "max_completion_tokens" : "max_tokens", c.maxTokens());
        if (temperature != null) {
            root.put("temperature", temperature);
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
