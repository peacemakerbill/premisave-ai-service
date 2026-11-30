package com.premisave.ai.support;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.llm.LlmClient;
import com.premisave.ai.llm.LlmException;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.util.Js;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** A model that answers from a script, so the agent loop can be tested without a provider. Every request it receives is kept. */
public class ScriptedLlm implements LlmClient {

    private final ProviderId id;
    private final List<Object> script = new ArrayList<>();
    private Object fallback;
    public final List<Llm.Request> requests = new ArrayList<>();
    public final List<Llm.Config> configs = new ArrayList<>();

    public ScriptedLlm(ProviderId id) {
        this.id = id;
    }

    public ScriptedLlm say(String text) {
        script.add(new Llm.Response(text, List.of(), "end_turn", 10, 5, "model-x", null));
        return this;
    }

    public ScriptedLlm call(String text, String toolName, String inputJson) {
        return call(text, new Llm.ToolCall("call_" + (script.size() + 1), toolName, Js.parse(inputJson)));
    }

    public ScriptedLlm call(String text, Llm.ToolCall... calls) {
        script.add(new Llm.Response(text, List.of(calls), "tool_use", 10, 5, "model-x", null));
        return this;
    }

    public ScriptedLlm fail(LlmException e) {
        script.add(e);
        return this;
    }

    public ScriptedLlm then(Function<Llm.Request, Llm.Response> f) {
        script.add(f);
        return this;
    }

    /** What to answer once the script has run out. */
    public ScriptedLlm always(Object response) {
        this.fallback = response;
        return this;
    }

    @Override
    public ProviderId id() {
        return id;
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized Llm.Response complete(Llm.Config config, Llm.Request request) {
        requests.add(request);
        configs.add(config);
        Object next = script.isEmpty() ? fallback : script.remove(0);
        if (next == null) {
            throw new IllegalStateException("The script ran out after " + requests.size() + " requests.");
        }
        if (next instanceof LlmException e) {
            throw e;
        }
        if (next instanceof Function<?, ?> f) {
            return ((Function<Llm.Request, Llm.Response>) f).apply(request);
        }
        return (Llm.Response) next;
    }

    @Override
    public List<String> models(Llm.Config config) {
        return List.of("model-x", "model-y");
    }

    public static Llm.ToolCall tool(String id, String name, String inputJson) {
        JsonNode in = Js.parse(inputJson);
        return new Llm.ToolCall(id, name, in);
    }
}
