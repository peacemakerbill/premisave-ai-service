package com.premisave.ai.support;

import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.Mention;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.store.ChatStore;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A ChatStore in memory that hands out copies, like a database does, so a change that is never saved shows up as a failing test. */
public class InMemoryChatStore implements ChatStore {

    private final Map<String, Conversation> conversations = new LinkedHashMap<>();
    private final Map<String, ChatMessage> messages = new LinkedHashMap<>();

    /** The conversation that was started last, for a test that needs its id while a run is still going. */
    public synchronized String lastConversationId() {
        String last = null;
        for (String id : conversations.keySet()) {
            last = id;
        }
        return last;
    }

    @Override
    public synchronized Conversation save(Conversation c) {
        conversations.put(c.id, copy(c));
        return copy(c);
    }

    @Override
    public synchronized Optional<Conversation> conversation(String id) {
        return Optional.ofNullable(conversations.get(id)).map(InMemoryChatStore::copy);
    }

    @Override
    public synchronized void update(String id, Map<String, Object> fields) {
        Conversation c = conversations.get(id);
        if (c == null) {
            return;
        }
        for (Map.Entry<String, Object> e : fields.entrySet()) {
            switch (e.getKey()) {
                case "title" -> c.title = (String) e.getValue();
                case "titleAuto" -> c.titleAuto = (Boolean) e.getValue();
                case "pinned" -> c.pinned = (Boolean) e.getValue();
                case "archived" -> c.archived = (Boolean) e.getValue();
                case "preview" -> c.preview = (String) e.getValue();
                case "lastProvider" -> c.lastProvider = (String) e.getValue();
                case "lastModel" -> c.lastModel = (String) e.getValue();
                default -> throw new IllegalArgumentException("Unknown field " + e.getKey());
            }
        }
        c.updatedAt = Instant.now();
    }

    @Override
    public synchronized List<Conversation> conversations(String userId, boolean archived, String query, int limit) {
        return conversations.values().stream().filter(c -> userId.equals(c.userId) && c.archived == archived)
                .filter(c -> query == null || query.isBlank() || (c.title != null && c.title.toLowerCase().contains(query.toLowerCase())))
                .sorted(Comparator.comparing((Conversation c) -> !c.pinned).thenComparing(c -> c.updatedAt, Comparator.reverseOrder()))
                .limit(limit).map(InMemoryChatStore::copy).toList();
    }

    @Override
    public synchronized void deleteConversation(String id) {
        conversations.remove(id);
        messages.values().removeIf(m -> id.equals(m.conversationId));
    }

    @Override
    public synchronized boolean tryStartRun(String id) {
        Conversation c = conversations.get(id);
        if (c == null) {
            return false;
        }
        boolean stale = c.runStartedAt != null && c.runStartedAt.isBefore(Instant.now().minus(Duration.ofMinutes(15)));
        if (Conversation.RUNNING.equals(c.runState) && !stale) {
            return false;
        }
        c.runState = Conversation.RUNNING;
        c.runStartedAt = Instant.now();
        c.cancelRequested = false;
        c.runError = null;
        return true;
    }

    @Override
    public synchronized void finishRun(String id, String state, String error) {
        Conversation c = conversations.get(id);
        if (c != null) {
            c.runState = state;
            c.runError = error == null || error.isBlank() ? null : error;
            c.runStartedAt = null;
            c.cancelRequested = false;
        }
    }

    @Override
    public synchronized void requestCancel(String id) {
        Conversation c = conversations.get(id);
        if (c != null) {
            c.cancelRequested = true;
        }
    }

    @Override
    public synchronized boolean cancelRequested(String id) {
        Conversation c = conversations.get(id);
        return c != null && c.cancelRequested;
    }

    @Override
    public synchronized long nextSeq(String conversationId) {
        return ++conversations.get(conversationId).seqCounter;
    }

    @Override
    public synchronized ChatMessage save(ChatMessage m) {
        messages.put(m.id, copy(m));
        return copy(m);
    }

    @Override
    public synchronized Optional<ChatMessage> message(String id) {
        return Optional.ofNullable(messages.get(id)).map(InMemoryChatStore::copy);
    }

    @Override
    public synchronized List<ChatMessage> messages(String conversationId) {
        return messages.values().stream().filter(m -> conversationId.equals(m.conversationId)).sorted(Comparator.comparingLong(m -> m.seq)).map(InMemoryChatStore::copy).toList();
    }

    @Override
    public synchronized List<ChatMessage> messagesChangedSince(String conversationId, Instant since) {
        return messages(conversationId).stream().filter(m -> m.updatedAt != null && m.updatedAt.isAfter(since)).toList();
    }

    @Override
    public synchronized void deleteMessagesFrom(String conversationId, long seq) {
        messages.values().removeIf(m -> conversationId.equals(m.conversationId) && m.seq >= seq);
    }

    @Override
    public synchronized int interruptRunning() {
        int n = 0;
        for (Conversation c : conversations.values()) {
            if (Conversation.RUNNING.equals(c.runState)) {
                c.runState = Conversation.ERROR;
                c.runError = "The service restarted while this was running.";
                n++;
            }
        }
        return n;
    }

    @Override
    public synchronized long countConversations() {
        return conversations.size();
    }

    @Override
    public synchronized long countMessages() {
        return messages.size();
    }

    /** Pretends a run was lost: the conversation is left RUNNING with no one working on it. */
    public synchronized void forceState(String id, String state) {
        Conversation c = conversations.get(id);
        c.runState = state;
        c.runStartedAt = Instant.now();
    }

    static Conversation copy(Conversation c) {
        Conversation o = new Conversation();
        o.id = c.id;
        o.userId = c.userId;
        o.title = c.title;
        o.titleAuto = c.titleAuto;
        o.pinned = c.pinned;
        o.archived = c.archived;
        o.preview = c.preview;
        o.runState = c.runState;
        o.runError = c.runError;
        o.runStartedAt = c.runStartedAt;
        o.cancelRequested = c.cancelRequested;
        o.seqCounter = c.seqCounter;
        o.lastProvider = c.lastProvider;
        o.lastModel = c.lastModel;
        o.createdAt = c.createdAt;
        o.updatedAt = c.updatedAt;
        return o;
    }

    static ChatMessage copy(ChatMessage m) {
        ChatMessage o = new ChatMessage();
        o.id = m.id;
        o.conversationId = m.conversationId;
        o.userId = m.userId;
        o.seq = m.seq;
        o.turnId = m.turnId;
        o.role = m.role;
        o.content = m.content;
        o.reasoning = m.reasoning;
        o.provider = m.provider;
        o.model = m.model;
        o.inputTokens = m.inputTokens;
        o.outputTokens = m.outputTokens;
        o.feedback = m.feedback;
        o.status = m.status;
        o.error = m.error;
        o.createdAt = m.createdAt;
        o.updatedAt = m.updatedAt;
        o.editedAt = m.editedAt;
        o.toolCalls = new ArrayList<>();
        for (ToolCallRecord r : m.toolCalls) {
            ToolCallRecord c = new ToolCallRecord();
            c.id = r.id;
            c.name = r.name;
            c.kind = r.kind;
            c.title = r.title;
            c.details = new ArrayList<>();
            for (ToolCallRecord.Detail d : r.details) {
                c.details.add(new ToolCallRecord.Detail(d.label, d.value));
            }
            c.input = r.input;
            c.status = r.status;
            c.output = r.output;
            c.summary = r.summary;
            c.risk = r.risk;
            c.approvedBy = r.approvedBy;
            c.durationMs = r.durationMs;
            c.startedAt = r.startedAt;
            o.toolCalls.add(c);
        }
        o.attachments = new ArrayList<>();
        for (AttachmentRef a : m.attachments) {
            o.attachments.add(new AttachmentRef(a.id, a.name, a.contentType, a.size));
        }
        o.mentions = new ArrayList<>();
        for (Mention t : m.mentions) {
            o.mentions.add(new Mention(t.kind, t.id, t.label, t.email, t.picture));
        }
        return o;
    }
}
