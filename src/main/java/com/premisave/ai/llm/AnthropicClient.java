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

    String body(Llm.Config c, Llm.Request r, Double temperature) {
        ObjectNode root = Js.object();
        root.put("model", c.model());
        root.put("max_tokens", c.maxTokens());
        if (temperature != null) {
            root.put("temperature", temperature);
        }
        if (r.system() != null && !r.system().isBlank()) {
            root.put("system", r.system());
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
        return new Llm.Response(text.toString(), calls, Js.str(j, "stop_reason"), Js.integer(usage, "input_tokens", 0), Js.integer(usage, "output_tokens", 0),
                model.isEmpty() ? requestedModel : model, null);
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
