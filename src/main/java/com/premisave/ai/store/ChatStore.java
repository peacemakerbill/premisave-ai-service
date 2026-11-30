package com.premisave.ai.store;

import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Where conversations and their messages live. The Mongo version is MongoChatStore. */
public interface ChatStore {

    Conversation save(Conversation conversation);

    Optional<Conversation> conversation(String id);

    /** Sets just these fields (title, titleAuto, pinned, archived, preview, lastProvider, lastModel), so a change never overwrites the run state. */
    void update(String id, java.util.Map<String, Object> fields);

    /** The person's conversations, pinned first then newest first. [query] filters by title or last words. */
    List<Conversation> conversations(String userId, boolean archived, String query, int limit);

    /** Removes the conversation and all its messages. */
    void deleteConversation(String id);

    /** Moves the conversation to RUNNING if nothing is running in it, in one atomic step. False when it is already running. */
    boolean tryStartRun(String id);

    void finishRun(String id, String state, String error);

    void requestCancel(String id);

    boolean cancelRequested(String id);

    /** The next message number in the conversation. */
    long nextSeq(String conversationId);

    ChatMessage save(ChatMessage message);

    Optional<ChatMessage> message(String id);

    /** Oldest first. */
    List<ChatMessage> messages(String conversationId);

    List<ChatMessage> messagesChangedSince(String conversationId, Instant since);

    /** Removes the messages numbered [seq] and above. */
    void deleteMessagesFrom(String conversationId, long seq);

    /** Marks every run that was RUNNING as ERROR, for after a restart. Returns how many. */
    int interruptRunning();

    long countConversations();

    long countMessages();
}
