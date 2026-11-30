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

    public record Request(String system, List<Message> messages, List<Tool> tools) {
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
