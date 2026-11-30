package com.premisave.ai.store;

import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Conversations and messages in MongoDB. The run lock is one atomic update, so two copies of the service can never run the same chat twice. */
@Repository
public class MongoChatStore implements ChatStore {

    /** A run that has been RUNNING this long is taken to be dead (its service stopped), so the chat can be used again. */
    static final Duration STALE_RUN = Duration.ofMinutes(15);

    private final MongoTemplate mongo;

    public MongoChatStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Conversation save(Conversation conversation) {
        return mongo.save(conversation);
    }

    @Override
    public Optional<Conversation> conversation(String id) {
        return Optional.ofNullable(mongo.findById(id, Conversation.class));
    }

    @Override
    public void update(String id, Map<String, Object> fields) {
        Update u = new Update().set("updatedAt", Instant.now());
        for (Map.Entry<String, Object> e : fields.entrySet()) {
            u.set(e.getKey(), e.getValue());
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), u, Conversation.class);
    }

    @Override
    public List<Conversation> conversations(String userId, boolean archived, String query, int limit) {
        Criteria c = Criteria.where("userId").is(userId);
        c = archived ? c.and("archived").is(true) : c.and("archived").ne(true);
        if (query != null && !query.isBlank()) {
            Pattern p = Pattern.compile(Pattern.quote(query.trim()), Pattern.CASE_INSENSITIVE);
            c = c.orOperator(Criteria.where("title").regex(p), Criteria.where("preview").regex(p));
        }
        Query q = Query.query(c).with(Sort.by(Sort.Order.desc("pinned"), Sort.Order.desc("updatedAt"))).limit(Math.max(1, Math.min(limit, 200)));
        return mongo.find(q, Conversation.class);
    }

    @Override
    public void deleteConversation(String id) {
        mongo.remove(Query.query(Criteria.where("conversationId").is(id)), ChatMessage.class);
        mongo.remove(Query.query(Criteria.where("_id").is(id)), Conversation.class);
    }

    @Override
    public boolean tryStartRun(String id) {
        Instant now = Instant.now();
        Criteria free = new Criteria().orOperator(
                Criteria.where("runState").ne(Conversation.RUNNING),
                Criteria.where("runStartedAt").lt(now.minus(STALE_RUN)));
        Query q = Query.query(Criteria.where("_id").is(id).andOperator(free));
        Update u = new Update().set("runState", Conversation.RUNNING).set("runStartedAt", now).set("cancelRequested", false)
                .unset("runError").set("updatedAt", now);
        Conversation got = mongo.findAndModify(q, u, new FindAndModifyOptions().returnNew(true), Conversation.class);
        return got != null;
    }

    @Override
    public void finishRun(String id, String state, String error) {
        Update u = new Update().set("runState", state).set("cancelRequested", false).unset("runStartedAt").set("updatedAt", Instant.now());
        if (error == null || error.isBlank()) {
            u.unset("runError");
        } else {
            u.set("runError", error);
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), u, Conversation.class);
    }

    @Override
    public void requestCancel(String id) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), new Update().set("cancelRequested", true), Conversation.class);
    }

    @Override
    public boolean cancelRequested(String id) {
        Query q = Query.query(Criteria.where("_id").is(id));
        q.fields().include("cancelRequested");
        Conversation c = mongo.findOne(q, Conversation.class);
        return c != null && c.cancelRequested;
    }

    @Override
    public long nextSeq(String conversationId) {
        Conversation c = mongo.findAndModify(Query.query(Criteria.where("_id").is(conversationId)), new Update().inc("seqCounter", 1),
                new FindAndModifyOptions().returnNew(true), Conversation.class);
        if (c == null) {
            throw new IllegalStateException("The conversation " + conversationId + " no longer exists.");
        }
        return c.seqCounter;
    }

    @Override
    public ChatMessage save(ChatMessage message) {
        return mongo.save(message);
    }

    @Override
    public Optional<ChatMessage> message(String id) {
        return Optional.ofNullable(mongo.findById(id, ChatMessage.class));
    }

    @Override
    public List<ChatMessage> messages(String conversationId) {
        return mongo.find(Query.query(Criteria.where("conversationId").is(conversationId)).with(Sort.by(Sort.Direction.ASC, "seq")), ChatMessage.class);
    }

    @Override
    public List<ChatMessage> messagesChangedSince(String conversationId, Instant since) {
        Criteria c = Criteria.where("conversationId").is(conversationId).and("updatedAt").gt(since);
        return mongo.find(Query.query(c).with(Sort.by(Sort.Direction.ASC, "seq")), ChatMessage.class);
    }

    @Override
    public void deleteMessagesFrom(String conversationId, long seq) {
        mongo.remove(Query.query(Criteria.where("conversationId").is(conversationId).and("seq").gte(seq)), ChatMessage.class);
    }

    @Override
    public int interruptRunning() {
        Update u = new Update().set("runState", Conversation.ERROR).set("runError", "The service restarted while this was running. Send the message again if you need to.")
                .unset("runStartedAt").set("cancelRequested", false);
        return (int) mongo.updateMulti(Query.query(Criteria.where("runState").is(Conversation.RUNNING)), u, Conversation.class).getModifiedCount();
    }

    @Override
    public long countConversations() {
        return mongo.count(new Query(), Conversation.class);
    }

    @Override
    public long countMessages() {
        return mongo.count(new Query(), ChatMessage.class);
    }
}
