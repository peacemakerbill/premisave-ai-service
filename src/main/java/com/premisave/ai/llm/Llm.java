package com.premisave.ai.llm;

import tools.jackson.databind.JsonNode;

import java.util.List;

/** The shapes the agent and the provider clients share. They know nothing about any one provider's wire format. */
public final class Llm {

    private Llm() {
    }

    public record Image(String mediaType, String base64) {
    }

    public record ToolCall(String id, String name, JsonNode input) {
    }

    public record ToolResult(String callId, String name, String content, boolean error) {
    }

    /**
     * role is user, assistant or tool. A user message has text and maybe images. An assistant message has text and maybe tool
     * calls, and [reasoning] when the provider sent its thinking back. A tool message carries the results of the calls of the
     * assistant message before it.
     */
    public record Message(String role, String text, List<Image> images, List<ToolCall> toolCalls, List<ToolResult> toolResults, String reasoning) {

        public static Message user(String text, List<Image> images) {
            return new Message("user", text, images == null ? List.of() : images, List.of(), List.of(), null);
        }

        public static Message assistant(String text, List<ToolCall> calls, String reasoning) {
            return new Message("assistant", text, List.of(), calls == null ? List.of() : calls, List.of(), reasoning);
        }

        public static Message tool(List<ToolResult> results) {
            return new Message("tool", "", List.of(), List.of(), results, null);
        }
    }

    /** A tool the model may call. [schema] is a JSON Schema object for its input. */
    public record Tool(String name, String description, JsonNode schema) {
    }

    /**
     * [cache] asks a provider that supports it (Claude) to keep the start of the request, the instructions, the tools and the chat so
     * far, so the next call does not have to read it all again. The other providers cache on their own.
     */
    public record Request(String system, List<Message> messages, List<Tool> tools, boolean cache) {

        public Request(String system, List<Message> messages, List<Tool> tools) {
            this(system, messages, tools, false);
        }
    }

    /** Where the system prompt turns from the part that stays the same into the part that changes every minute (the clock). */
    public static final String VOLATILE = "\n## Now\n";

    /** Receives the words of an answer as the model writes them. */
    public interface Sink {

        void text(String delta);

        /** What was received so far is void, because the answer starts again, from another provider or without streaming. */
        default void reset() {
        }
    }

    /** Thrown by a Sink to stop a stream that is no longer wanted, for example when the person pressed Stop. */
    @SuppressWarnings("serial")
    public static final class Aborted extends RuntimeException {

        public Aborted() {
            super("The answer was stopped.", null, false, false);
        }
    }

    public record Response(String text, List<ToolCall> toolCalls, String stopReason, int inputTokens, int outputTokens, String model, String reasoning) {
    }

    /** What a client needs to reach one provider. [temperature] is null to leave the provider's default. */
    public record Config(ProviderId id, String apiKey, String model, String baseUrl, int maxTokens, Double temperature) {

        public Config withKey(String key) {
            return new Config(id, key, model, baseUrl, maxTokens, temperature);
        }

        public Config withModel(String m) {
            return new Config(id, apiKey, m, baseUrl, maxTokens, temperature);
        }

        public Config withMaxTokens(int tokens) {
            return new Config(id, apiKey, model, baseUrl, tokens, temperature);
        }
    }
}
