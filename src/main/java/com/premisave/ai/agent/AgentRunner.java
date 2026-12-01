package com.premisave.ai.agent;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.llm.LlmException;
import com.premisave.ai.llm.ProviderRouter;
import com.premisave.ai.mail.ActionReceipts;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.ToolCallRecord;
import com.premisave.ai.security.Disclosure;
import com.premisave.ai.security.Principal;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.security.ToolOutputGuard;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.ChatStore;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.tools.Presenter;
import com.premisave.ai.tools.Risk;
import com.premisave.ai.tools.Tool;
import com.premisave.ai.tools.ToolContext;
import com.premisave.ai.tools.ToolPolicy;
import com.premisave.ai.tools.ToolRegistry;
import com.premisave.ai.tools.ToolResult;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The agent's loop. It asks the model what to do, runs the tools it names, hands the results back, and repeats until the model
 * answers in words, a step limit is reached, the person presses Stop, or something needs the person's approval.
 *
 * One run holds the conversation's run lock (see ChatStore.tryStartRun), so a conversation never has two runs at once. When a run
 * stops to ask for approval it ends; the person's decision starts a new run that picks up exactly where it stopped.
 * Every call the model makes is saved on its message before it runs, with a status that says where it is: PENDING_APPROVAL,
 * APPROVED (cleared to run), RUNNING, DONE, ERROR or DENIED. A call that was RUNNING when a run was lost is never run again.
 */
@Component
public class AgentRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentRunner.class);

    static final String STOPPED = "STOPPED";
    private static final int OUTPUT_CAP = 100_000;

    private final ChatStore chats;
    private final LibraryStore library;
    private final ProviderRouter router;
    private final ToolRegistry tools;
    private final ToolPolicy policy;
    private final PromptBuilder prompts;
    private final SettingsService settings;
    private final ActionReceipts receipts;

    public AgentRunner(ChatStore chats, LibraryStore library, ProviderRouter router, ToolRegistry tools, ToolPolicy policy,
                       PromptBuilder prompts, SettingsService settings, ActionReceipts receipts) {
        this.receipts = receipts;
        this.chats = chats;
        this.library = library;
        this.router = router;
        this.tools = tools;
        this.policy = policy;
        this.prompts = prompts;
        this.settings = settings;
    }

    /** Runs until the agent needs the person or is done. The caller holds the run lock. Never throws. */
    public void run(Principal who, String conversationId, String timezone) {
        String state = Conversation.IDLE;
        String error = null;
        try {
            String result = loop(who, conversationId, timezone);
            state = result.equals(STOPPED) ? Conversation.IDLE : result;
        } catch (LlmException e) {
            log.warn("The model could not answer in {}: {}", conversationId, e.getMessage());
            state = Conversation.ERROR;
            error = Disclosure.forPerson(e);
            recordFailure(who, conversationId, error);
        } catch (RuntimeException e) {
            log.error("The agent failed in {}", conversationId, e);
            state = Conversation.ERROR;
            error = Disclosure.FAILED;
            recordFailure(who, conversationId, error);
        } finally {
            try {
                chats.finishRun(conversationId, state, error);
            } catch (RuntimeException e) {
                log.error("Could not release the run lock of {}", conversationId, e);
            }
        }
    }

    private String loop(Principal who, String conversationId, String timezone) {
        Conversation conv = chats.conversation(conversationId).orElse(null);
        if (conv == null) {
            return Conversation.IDLE;
        }
        int maxSteps = Math.max(1, settings.integer(SettingsCatalog.MAX_STEPS, 12));
        List<ChatMessage> all = chats.messages(conversationId);
        if (all.isEmpty()) {
            return Conversation.IDLE;
        }
        ChatMessage last = all.get(all.size() - 1);
        String turnId = last.turnId == null ? Ids.shortId("turn_") : last.turnId;
        if ("assistant".equals(last.role)) {
            if (last.toolCalls.isEmpty()) {
                return Conversation.IDLE;
            }
            // The last message made calls, so the model has not seen their results yet: finish what is open, then ask it again.
            String state = settle(who, last, timezone);
            if (!state.isEmpty()) {
                return state;
            }
        }
        int steps = 0;
        for (ChatMessage m : all) {
            if ("assistant".equals(m.role) && turnId.equals(m.turnId)) {
                steps++;
            }
        }
        while (true) {
            if (chats.cancelRequested(conversationId)) {
                return STOPPED;
            }
            if (steps >= maxSteps) {
                note(who, conversationId, turnId, "I stopped after " + maxSteps + " steps without finishing. Tell me to continue and I will pick up from here.");
                return Conversation.IDLE;
            }
            steps++;
            all = chats.messages(conversationId);
            Llm.Request request = new Llm.Request(prompts.system(who, timezone),
                    Transcript.build(all, settings.integer(SettingsCatalog.HISTORY, 40), id -> library.attachment(id), id -> library.report(id), true),
                    tools.forModel());
            ProviderRouter.Routed routed = router.complete(request);
            Llm.Response response = routed.response();

            ChatMessage m = new ChatMessage();
            m.id = Ids.uuid();
            m.conversationId = conversationId;
            m.userId = who.owner();
            m.seq = chats.nextSeq(conversationId);
            m.turnId = turnId;
            m.role = "assistant";
            m.content = Disclosure.scrub(Text.orEmpty(response.text()));
            m.reasoning = response.reasoning();
            m.provider = routed.provider().name();
            m.model = response.model();
            m.inputTokens = response.inputTokens();
            m.outputTokens = response.outputTokens();
            m.createdAt = Instant.now();
            m.updatedAt = m.createdAt;
            Set<String> seen = new HashSet<>();
            for (Llm.ToolCall c : response.toolCalls()) {
                m.toolCalls.add(prepare(c, seen, conversationId, who));
            }
            m.status = m.toolCalls.isEmpty() ? "done" : "running";
            chats.save(m);
            chats.update(conversationId, Map.of("lastProvider", m.provider, "lastModel", Text.orEmpty(m.model)));
            if (m.toolCalls.isEmpty()) {
                if (!Text.blank(m.content)) {
                    chats.update(conversationId, Map.of("preview", Text.clip(m.content.replace('\n', ' '), 140)));
                }
                return Conversation.IDLE;
            }
            String state = settle(who, m, timezone);
            if (!state.isEmpty()) {
                return state;
            }
        }
    }

    /** Decides what to do with a call the model asked for: refuse it, ask the person, or clear it to run. */
    private ToolCallRecord prepare(Llm.ToolCall c, Set<String> seen, String conversationId, Principal who) {
        ToolCallRecord rec = new ToolCallRecord();
        String id = Text.blank(c.id()) ? Ids.shortId("call_") : c.id();
        while (!seen.add(id)) {
            id = id + "x";
        }
        rec.id = id;
        rec.name = c.name();
        JsonNode input = c.input() != null && c.input().isObject() ? c.input() : Js.object();
        rec.input = Js.write(input);
        Optional<Tool> found = tools.find(c.name());
        if (found.isEmpty()) {
            Presenter.View unknown = Presenter.fallback(c.name(), null);
            rec.kind = unknown.kind();
            rec.title = unknown.title();
            rec.status = ToolCallRecord.ERROR;
            rec.summary = "Unknown tool " + Text.clip(String.valueOf(c.name()), 80);
            rec.output = fail("There is no tool called " + c.name() + ". The tools are: " + String.join(", ", tools.enabled().stream().map(Tool::name).toList()) + ".");
            return rec;
        }
        Tool tool = found.get();
        rec.summary = Redactor.text(Text.clip(tool.summary(input), 1500));
        Risk risk = tool.risk(input);
        rec.risk = risk.name();
        Presenter.View view = Presenter.of(c.name(), input, risk);
        rec.kind = view.kind();
        rec.title = view.title();
        rec.details = view.details();
        String refusal = tool.refusal(input);
        if (refusal != null) {
            rec.status = ToolCallRecord.ERROR;
            rec.output = fail(refusal);
            audit(who, conversationId, rec, "Refused: " + refusal);
            return rec;
        }
        if (policy.needsApproval(risk)) {
            rec.status = ToolCallRecord.PENDING;
        } else {
            rec.status = ToolCallRecord.APPROVED;
            rec.approvedBy = "auto";
        }
        return rec;
    }

    /**
     * Runs the calls of a message that are cleared to run. Returns "" when every call is finished and the loop can go on, WAITING
     * when something still needs the person, or STOPPED when the person pressed Stop.
     */
    String settle(Principal who, ChatMessage m, String timezone) {
        boolean changed = false;
        for (ToolCallRecord rec : m.toolCalls) {
            if (ToolCallRecord.RUNNING.equals(rec.status)) {
                rec.status = ToolCallRecord.ERROR;
                rec.output = fail("This call was interrupted, so it may or may not have gone through. Check the result before doing it again.");
                changed = true;
            }
        }
        if (changed) {
            touch(m);
        }
        for (ToolCallRecord rec : m.toolCalls) {
            if (!ToolCallRecord.APPROVED.equals(rec.status)) {
                continue;
            }
            if (chats.cancelRequested(m.conversationId)) {
                rec.status = ToolCallRecord.DENIED;
                rec.output = fail("The person pressed Stop before this ran.");
                touch(m);
                continue;
            }
            execute(who, m, rec, timezone);
        }
        if (chats.cancelRequested(m.conversationId)) {
            denyPending(m, "The person pressed Stop.");
            m.status = "stopped";
            touch(m);
            return STOPPED;
        }
        boolean pending = m.toolCalls.stream().anyMatch(r -> ToolCallRecord.PENDING.equals(r.status));
        m.status = pending ? "waiting" : "done";
        touch(m);
        return pending ? Conversation.WAITING : "";
    }

    private void execute(Principal who, ChatMessage m, ToolCallRecord rec, String timezone) {
        Optional<Tool> found = tools.find(rec.name);
        JsonNode input = Js.parseOrNull(rec.input);
        if (input == null || !input.isObject()) {
            input = Js.object();
        }
        if (found.isEmpty()) {
            rec.status = ToolCallRecord.ERROR;
            rec.output = fail("The tool " + rec.name + " is switched off.");
            touch(m);
            return;
        }
        Tool tool = found.get();
        String refusal = tool.refusal(input);
        if (refusal != null) {
            rec.status = ToolCallRecord.ERROR;
            rec.output = fail(refusal);
            audit(who, m.conversationId, rec, "Refused: " + refusal);
            touch(m);
            return;
        }
        rec.status = ToolCallRecord.RUNNING;
        rec.startedAt = Instant.now();
        touch(m);
        long started = System.currentTimeMillis();
        ToolResult result;
        try {
            result = tool.run(new ToolContext(who, m.conversationId, timezone, rec.approvedBy), input);
        } catch (RuntimeException e) {
            log.warn("Tool {} failed: {}", rec.name, e.toString());
            result = ToolResult.fail("The tool failed. Tell the person it could not be done.");
        }
        rec.durationMs = System.currentTimeMillis() - started;
        // Secrets are hidden and instructions in the data are flagged before anything reads the answer: the model, the saved chat and the person.
        rec.output = Text.clip(ToolOutputGuard.clean(result.content()), OUTPUT_CAP);
        rec.status = result.error() ? ToolCallRecord.ERROR : ToolCallRecord.DONE;
        touch(m);
        receipts.afterRun(who, rec, timezone);
    }

    /** Marks every call that waits for the person as declined. */
    void denyPending(ChatMessage m, String why) {
        for (ToolCallRecord rec : m.toolCalls) {
            if (ToolCallRecord.PENDING.equals(rec.status)) {
                rec.status = ToolCallRecord.DENIED;
                rec.output = fail(why);
            }
        }
    }

    private void note(Principal who, String conversationId, String turnId, String text) {
        ChatMessage m = new ChatMessage();
        m.id = Ids.uuid();
        m.conversationId = conversationId;
        m.userId = who.owner();
        m.seq = chats.nextSeq(conversationId);
        m.turnId = turnId;
        m.role = "assistant";
        m.content = text;
        m.createdAt = Instant.now();
        m.updatedAt = m.createdAt;
        chats.save(m);
    }

    private void recordFailure(Principal who, String conversationId, String error) {
        try {
            List<ChatMessage> all = chats.messages(conversationId);
            String turnId = all.isEmpty() ? Ids.shortId("turn_") : all.get(all.size() - 1).turnId;
            ChatMessage m = new ChatMessage();
            m.id = Ids.uuid();
            m.conversationId = conversationId;
            m.userId = who.owner();
            m.seq = chats.nextSeq(conversationId);
            m.turnId = turnId;
            m.role = "assistant";
            m.status = "error";
            m.error = error;
            m.createdAt = Instant.now();
            m.updatedAt = m.createdAt;
            chats.save(m);
        } catch (RuntimeException e) {
            log.warn("Could not save the failure message: {}", e.getMessage());
        }
    }

    private void touch(ChatMessage m) {
        m.updatedAt = Instant.now();
        chats.save(m);
    }

    void audit(Principal who, String conversationId, ToolCallRecord rec, String error) {
        try {
            AuditEntry a = new AuditEntry();
            a.id = Ids.uuid();
            a.userId = who.owner();
            a.email = who.email();
            a.conversationId = conversationId;
            a.tool = rec.name;
            a.risk = rec.risk;
            a.ok = false;
            a.summary = Redactor.text(Text.clip(rec.summary, 900));
            a.error = Redactor.text(Text.clip(error, 300));
            a.createdAt = Instant.now();
            JsonNode in = Js.parseOrNull(rec.input);
            if (in != null && "call_api".equals(rec.name)) {
                a.service = Js.str(in, "service");
                a.method = Text.upper(Js.str(in, "method"));
                a.path = Js.str(in, "path");
            }
            library.save(a);
        } catch (RuntimeException e) {
            log.warn("Could not write the audit entry: {}", e.getMessage());
        }
    }

    private static String fail(String message) {
        return Js.write(Map.of("error", message));
    }
}
