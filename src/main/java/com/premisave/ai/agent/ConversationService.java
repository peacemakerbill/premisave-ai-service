package com.premisave.ai.agent;

import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.security.Principal;
import com.premisave.ai.store.ChatStore;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Creating, finding, renaming and removing a person's conversations. A conversation can only be reached by the person who owns it. */
@Service
public class ConversationService {

    private final ChatStore chats;

    public ConversationService(ChatStore chats) {
        this.chats = chats;
    }

    public Conversation create(Principal who, String title) {
        Conversation c = new Conversation();
        c.id = Ids.uuid();
        c.userId = who.owner();
        c.createdAt = Instant.now();
        c.updatedAt = c.createdAt;
        if (Text.blank(title)) {
            c.title = "New chat";
            c.titleAuto = true;
        } else {
            c.title = Text.clip(title.trim(), 120);
            c.titleAuto = false;
        }
        return chats.save(c);
    }

    /** The conversation, when it exists and belongs to this person. Someone else's conversation looks the same as a missing one. */
    public Conversation owned(Principal who, String id) {
        return chats.conversation(id).filter(c -> who.owner().equals(c.userId)).orElseThrow(() -> AiException.notFound("That conversation does not exist."));
    }

    public List<Conversation> list(Principal who, boolean archived, String query, int limit) {
        return chats.conversations(who.owner(), archived, query, limit);
    }

    public List<ChatMessage> messages(Principal who, String id, Instant since) {
        owned(who, id);
        return since == null ? chats.messages(id) : chats.messagesChangedSince(id, since);
    }

    public Conversation rename(Principal who, String id, String title) {
        owned(who, id);
        if (Text.blank(title)) {
            throw AiException.badRequest("Give the chat a name.");
        }
        Map<String, Object> f = new HashMap<>();
        f.put("title", Text.clip(title.trim(), 120));
        f.put("titleAuto", false);
        chats.update(id, f);
        return owned(who, id);
    }

    public Conversation pin(Principal who, String id, boolean pinned) {
        owned(who, id);
        chats.update(id, Map.of("pinned", pinned));
        return owned(who, id);
    }

    public Conversation archive(Principal who, String id, boolean archived) {
        owned(who, id);
        chats.update(id, Map.of("archived", archived));
        return owned(who, id);
    }

    public void delete(Principal who, String id) {
        Conversation c = owned(who, id);
        if (Conversation.RUNNING.equals(c.runState) && c.runStartedAt != null && c.runStartedAt.isAfter(Instant.now().minusSeconds(120))) {
            throw AiException.conflict("The agent is still working in this chat. Press Stop first.");
        }
        chats.deleteConversation(id);
    }
}
