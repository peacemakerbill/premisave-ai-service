package com.premisave.ai.llm;

import java.util.List;

/** One provider's wire format. */
public interface LlmClient {

    ProviderId id();

    /** Sends the conversation and returns the model's answer, which may ask for tools. Throws LlmException. */
    Llm.Response complete(Llm.Config config, Llm.Request request);

    /**
     * Like complete, but hands the words to [sink] as they arrive. The returned response is the whole answer, the same as complete
     * gives. A client that cannot stream just answers whole, which is the default.
     */
    default Llm.Response stream(Llm.Config config, Llm.Request request, Llm.Sink sink) {
        return complete(config, request);
    }

    /** The model ids the key can use, best effort. Throws LlmException. */
    List<String> models(Llm.Config config);
}
