package com.premisave.ai.llm;

import java.util.List;

/** One provider's wire format. */
public interface LlmClient {

    ProviderId id();

    /** Sends the conversation and returns the model's answer, which may ask for tools. Throws LlmException. */
    Llm.Response complete(Llm.Config config, Llm.Request request);

    /** The model ids the key can use, best effort. Throws LlmException. */
    List<String> models(Llm.Config config);
}
