package com.premisave.ai.agent;

import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.llm.ProviderRouter;
import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AttachmentRef;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.Mention;
import com.premisave.ai.model.Report;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.security.Principal;
import com.premisave.ai.security.RateLimiter;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.ChatStore;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Text;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * What the person can do in a chat: send a message, approve or decline what the agent wants to do, stop it, ask again, edit a
 * message. Each of these checks that the chat is theirs, then either changes saved state or starts a run on the agent's own
 * threads and returns at once; the app polls for the messages.
 */
@Service
public class AgentService {

    static final int MAX_TEXT = 20_000;
    static final int MAX_ATTACHMENTS = 6;
    static final int MAX_MENTIONS = 12;

    /** The saved message the person just sent, and the conversation it went into. */
    public record Sent(Conversation conversation, ChatMessage message) {
    }

    private final ChatStore chats;
    private final LibraryStore library;
    private final ConversationService conversations;
    private final AgentRunner runner;
    private final ProviderRouter router;
    private final SettingsService settings;
    private final RateLimiter limiter;
    private final Executor executor;

    public AgentService(ChatStore chats, LibraryStore library, ConversationService conversations, AgentRunner runner, ProviderRouter router,
                        SettingsService settings, RateLimiter limiter, @Qualifier("aiExecutor") Executor executor) {
        this.chats = chats;
        this.library = library;
        this.conversations = conversations;
        this.runner = runner;
        this.router = router;
        this.settings = settings;
        this.limiter = limiter;
        this.executor = executor;
    }

    /** Sends a message. A null conversationId starts a new chat. */
    public Sent send(Principal who, String conversationId, String text, List<String> attachmentIds, List<Mention> mentions, String timezone) {
        gate(who);
        String body = Text.trim(text);
        List<String> ids = attachmentIds == null ? List.of() : attachmentIds;
        if (body.isEmpty() && ids.isEmpty()) {
            throw AiException.badRequest("Write a message first.");
        }
        if (body.length() > MAX_TEXT) {
            throw AiException.badRequest("That message is too long. The limit is " + MAX_TEXT + " characters. Attach a file for long text.");
        }
        List<AttachmentRef> refs = attachments(who, ids);
        List<Mention> tags = mentions(who, mentions);

        Conversation conv = Text.blank(conversationId) ? conversations.create(who, null) : conversations.owned(who, conversationId);
        if (Conversation.WAITING.equals(conv.runState)) {
            declinePending(conv.id, "The person sent a new message instead of answering.");
        }
        if (!chats.tryStartRun(conv.id)) {
            throw AiException.conflict("Premisave AI is still working on your last message. Wait for it, or press Stop.");
        }
        try {
            ChatMessage m = new ChatMessage();
            m.id = Ids.uuid();
            m.conversationId = conv.id;
            m.userId = who.owner();
            m.seq = chats.nextSeq(conv.id);
            m.turnId = Ids.shortId("turn_");
            m.role = "user";
            m.content = body;
            m.attachments = refs;
            m.mentions = tags;
            m.createdAt = Instant.now();
            m.updatedAt = m.createdAt;
            chats.save(m);
            Map<String, Object> f = new HashMap<>();
            f.put("preview", Text.clip(body.replace('\n', ' '), 140));
            if (conv.titleAuto) {
                f.put("title", titleFrom(body, refs));
            }
            chats.update(conv.id, f);
            launch(who, conv.id, timezone);
            return new Sent(conversations.owned(who, conv.id), m);
        } catch (RuntimeException e) {
            chats.finishRun(conv.id, Conversation.IDLE, null);
            throw e;
        }
    }

    /**
     * The person's answer to the calls a message is waiting on. [decisions] maps a call id to true (approve) or false (decline). When
     * nothing is left to answer, the run carries on.
     */
    public ChatMessage decide(Principal who, String conversationId, String messageId, Map<String, Boolean> decisions, String timezone) {
        gate(who);
        conversations.owned(who, conversationId);
        ChatMessage m = chats.message(messageId).filter(x -> conversationId.equals(x.conversationId)).orElseThrow(() -> AiException.notFound("That message does not exist."));
        if (decisions == null || decisions.isEmpty()) {
            throw AiException.badRequest("Say which calls to approve or decline.");
        }
        Set<String> known = new HashSet<>();
        for (ToolCallRecord r : m.toolCalls) {
            known.add(r.id);
        }
        for (String id : decisions.keySet()) {
            if (!known.contains(id)) {
                throw AiException.badRequest("That message has no call " + id + ".");
            }
        }
        for (ToolCallRecord r : m.toolCalls) {
            Boolean yes = decisions.get(r.id);
            if (yes == null) {
                continue;
            }
            if (!ToolCallRecord.PENDING.equals(r.status)) {
                throw AiException.conflict("That was already answered.");
            }
            if (yes) {
                r.status = ToolCallRecord.APPROVED;
                r.approvedBy = who.label();
            } else {
                r.status = ToolCallRecord.DENIED;
                r.output = "{\"error\":\"The person declined this action. Do not try it again or look for another way to do it.\"}";
                runner.audit(who, conversationId, r, "Declined by " + who.label());
            }
        }
        m.updatedAt = Instant.now();
        boolean stillPending = m.toolCalls.stream().anyMatch(r -> ToolCallRecord.PENDING.equals(r.status));
        m.status = stillPending ? "waiting" : "running";
        chats.save(m);
        if (!stillPending && chats.tryStartRun(conversationId)) {
            try {
                launch(who, conversationId, timezone);
            } catch (RuntimeException e) {
                chats.finishRun(conversationId, Conversation.WAITING, null);
                throw e;
            }
        }
        return chats.message(messageId).orElse(m);
    }

    /** Asks the agent to stop. A run in progress stops after the call it is making; a chat that is only waiting for approval is closed at once. */
    public Conversation stop(Principal who, String conversationId) {
        Conversation c = conversations.owned(who, conversationId);
        if (Conversation.RUNNING.equals(c.runState)) {
            chats.requestCancel(conversationId);
        } else if (Conversation.WAITING.equals(c.runState)) {
            declinePending(conversationId, "The person pressed Stop.");
            chats.finishRun(conversationId, Conversation.IDLE, null);
        }
        return conversations.owned(who, conversationId);
    }

    /** Throws away the agent's last answer and asks again. */
    public Conversation regenerate(Principal who, String conversationId, String timezone) {
        gate(who);
        conversations.owned(who, conversationId);
        List<ChatMessage> all = chats.messages(conversationId);
        ChatMessage lastUser = null;
        for (ChatMessage m : all) {
            if ("user".equals(m.role)) {
                lastUser = m;
            }
        }
        if (lastUser == null) {
            throw AiException.badRequest("There is nothing to ask again.");
        }
        return restartFrom(who, conversationId, lastUser, timezone);
    }

    /** Changes one of the person's messages and asks again from there. Everything after it is removed. */
    public Conversation edit(Principal who, String conversationId, String messageId, String text, String timezone) {
        gate(who);
        conversations.owned(who, conversationId);
        ChatMessage m = chats.message(messageId).filter(x -> conversationId.equals(x.conversationId) && "user".equals(x.role))
                .orElseThrow(() -> AiException.notFound("That message does not exist."));
        String body = Text.trim(text);
        if (body.isEmpty() || body.length() > MAX_TEXT) {
            throw AiException.badRequest("Write the new message, up to " + MAX_TEXT + " characters.");
        }
        m.content = body;
        m.editedAt = Instant.now();
        m.updatedAt = m.editedAt;
        return restartFrom(who, conversationId, m, timezone);
    }

    public ChatMessage feedback(Principal who, String conversationId, String messageId, String value) {
        conversations.owned(who, conversationId);
        ChatMessage m = chats.message(messageId).filter(x -> conversationId.equals(x.conversationId) && "assistant".equals(x.role))
                .orElseThrow(() -> AiException.notFound("That message does not exist."));
        String v = Text.upper(value);
        m.feedback = v.equals("UP") || v.equals("DOWN") ? v : null;
        m.updatedAt = Instant.now();
        return chats.save(m);
    }

    private Conversation restartFrom(Principal who, String conversationId, ChatMessage userMessage, String timezone) {
        if (!chats.tryStartRun(conversationId)) {
            throw AiException.conflict("Premisave AI is still working in this chat. Wait for it, or press Stop.");
        }
        try {
            chats.deleteMessagesFrom(conversationId, userMessage.seq + 1);
            chats.save(userMessage);
            chats.update(conversationId, Map.of("preview", Text.clip(userMessage.content.replace('\n', ' '), 140)));
            launch(who, conversationId, timezone);
        } catch (RuntimeException e) {
            chats.finishRun(conversationId, Conversation.IDLE, null);
            throw e;
        }
        return conversations.owned(who, conversationId);
    }

    private void launch(Principal who, String conversationId, String timezone) {
        executor.execute(() -> runner.run(who, conversationId, timezone));
    }

    private void declinePending(String conversationId, String why) {
        List<ChatMessage> all = chats.messages(conversationId);
        for (ChatMessage m : all) {
            boolean changed = false;
            for (ToolCallRecord r : m.toolCalls) {
                if (ToolCallRecord.PENDING.equals(r.status)) {
                    r.status = ToolCallRecord.DENIED;
                    r.output = "{\"error\":\"" + why + "\"}";
                    changed = true;
                }
            }
            if (changed) {
                m.status = "stopped";
                m.updatedAt = Instant.now();
                chats.save(m);
            }
        }
    }

    private void gate(Principal who) {
        if (settings.flagOff(SettingsCatalog.ENABLED)) {
            throw AiException.unavailable("AI_OFF", "Premisave AI is switched off by an administrator.");
        }
        if (router.order().stream().noneMatch(router::configured)) {
            ProviderId active = router.active();
            throw AiException.unavailable("NO_KEY", active.label() + " has no API key yet. An administrator can add one under Settings, Premisave AI, or in the service's .env file.");
        }
        if (!limiter.allow(who.owner(), settings.integer(SettingsCatalog.RATE_LIMIT, 30))) {
            throw new AiException(429, "TOO_MANY_REQUESTS", "You are sending messages too fast. Wait a moment and try again.");
        }
    }

    private List<AttachmentRef> attachments(Principal who, List<String> ids) {
        if (ids.size() > MAX_ATTACHMENTS) {
            throw AiException.badRequest("You can attach up to " + MAX_ATTACHMENTS + " files to one message.");
        }
        List<AttachmentRef> out = new ArrayList<>();
        for (String id : ids) {
            Attachment a = library.attachment(id).filter(x -> who.owner().equals(x.userId)).orElseThrow(() -> AiException.badRequest("One of the attached files is no longer there. Attach it again."));
            out.add(new AttachmentRef(a.id, a.name, a.contentType, a.size));
        }
        return out;
    }

    /** A profile picture address worth keeping: a web address or a path on the server, not too long, otherwise nothing. */
    private static String picture(String value) {
        String v = Text.orEmpty(value).trim();
        boolean address = v.startsWith("https://") || v.startsWith("http://") || v.startsWith("/");
        return address && v.length() <= 500 && v.indexOf(' ') < 0 ? v : null;
    }

    /** Keeps only tags that are real: known services, the person's own reports, and accounts with an id. */
    private List<Mention> mentions(Principal who, List<Mention> wanted) {
        List<Mention> out = new ArrayList<>();
        if (wanted == null) {
            return out;
        }
        for (Mention t : wanted) {
            if (t == null || out.size() >= MAX_MENTIONS) {
                continue;
            }
            String kind = Text.upper(t.kind);
            switch (kind) {
                case "SERVICE" -> {
                    String id = Text.lower(t.id);
                    if (ServiceRegistry.IDS.contains(id)) {
                        out.add(new Mention("SERVICE", id, id, null));
                    }
                }
                case "REPORT" -> {
                    Optional<Report> r = library.report(Text.orEmpty(t.id)).filter(x -> who.owner().equals(x.userId));
                    r.ifPresent(x -> out.add(new Mention("REPORT", x.id, x.title, null)));
                }
                case "PERSON" -> {
                    if (!Text.blank(t.id) && t.id.length() <= 100) {
                        out.add(new Mention("PERSON", t.id.trim(), Text.clip(Text.orEmpty(t.label).trim(), 120), Text.clip(Text.orEmpty(t.email).trim(), 160), picture(t.picture)));
                    }
                }
                default -> {
                }
            }
        }
        return out;
    }

    static String titleFrom(String body, List<AttachmentRef> refs) {
        String base = body.replaceAll("\\s+", " ").trim();
        if (base.isEmpty() && !refs.isEmpty()) {
            base = refs.get(0).name;
        }
        return Text.clip(base, 60);
    }
}
