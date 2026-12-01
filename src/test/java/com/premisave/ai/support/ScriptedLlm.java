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
    /** Which requests came in through stream, in order: true for stream, false for complete. */
    public final List<Boolean> streamed = new ArrayList<>();
    /** Called after each piece of an answer has been handed to the sink, so a test can look at the world mid-answer. */
    public Runnable afterPiece = () -> { };
    private int pieceSize = 4;

    /** Words written, then a failure: what a stream that breaks part way looks like. */
    public record Partial(String words, RuntimeException then) {
    }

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

    public ScriptedLlm partial(String words, RuntimeException then) {
        script.add(new Partial(words, then));
        return this;
    }

    public ScriptedLlm pieces(int size) {
        this.pieceSize = size;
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
    public synchronized Llm.Response complete(Llm.Config config, Llm.Request request) {
        streamed.add(false);
        Object next = take(config, request);
        if (next instanceof Partial p) {
            throw p.then();
        }
        return answer(next, request);
    }

    /** Answers like complete, but hands the words to the sink a few characters at a time first. */
    @Override
    public synchronized Llm.Response stream(Llm.Config config, Llm.Request request, Llm.Sink sink) {
        streamed.add(true);
        Object next = take(config, request);
        if (next instanceof Partial p) {
            sink.text(p.words());
            afterPiece.run();
            throw p.then();
        }
        Llm.Response r = answer(next, request);
        String text = r.text() == null ? "" : r.text();
        for (int i = 0; i < text.length(); i += pieceSize) {
            sink.text(text.substring(i, Math.min(text.length(), i + pieceSize)));
            afterPiece.run();
        }
        return r;
    }

    private Object take(Llm.Config config, Llm.Request request) {
        requests.add(request);
        configs.add(config);
        Object next = script.isEmpty() ? fallback : script.remove(0);
        if (next == null) {
            throw new IllegalStateException("The script ran out after " + requests.size() + " requests.");
        }
        return next;
    }

    @SuppressWarnings("unchecked")
    private Llm.Response answer(Object next, Llm.Request request) {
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
