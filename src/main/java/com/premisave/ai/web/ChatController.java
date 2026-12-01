package com.premisave.ai.web;

import com.premisave.ai.agent.AgentService;
import com.premisave.ai.agent.AttachmentService;
import com.premisave.ai.agent.ConversationService;
import com.premisave.ai.agent.MentionService;
import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.ChatMessage;
import com.premisave.ai.model.Conversation;
import com.premisave.ai.model.Mention;
import com.premisave.ai.files.ReportFiles;
import com.premisave.ai.model.Report;
import com.premisave.ai.prefs.PreferenceService;
import com.premisave.ai.security.CurrentUser;
import com.premisave.ai.security.Principal;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.tools.CreateReportTool;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.ApiResponse;
import com.premisave.ai.util.Text;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The chat API the app and the console use. Every call is the signed in person's own: they only ever see their own chats, reports and files. */
@RestController
@RequestMapping("/api/ai")
public class ChatController {

    public record NewConversation(String title) {
    }

    public record Edit(String title, Boolean pinned, Boolean archived) {
    }

    public record Chat(String conversationId, String text, List<String> attachmentIds, List<Mention> mentions) {
    }

    public record Decisions(Map<String, Boolean> decisions) {
    }

    public record NewText(String text) {
    }

    public record Feedback(String value) {
    }

    private final AgentService agent;
    private final ConversationService conversations;
    private final MentionService mentions;
    private final AttachmentService attachments;
    private final LibraryStore library;
    private final PreferenceService preferences;

    public ChatController(AgentService agent, ConversationService conversations, MentionService mentions, AttachmentService attachments, LibraryStore library,
                          PreferenceService preferences) {
        this.agent = agent;
        this.conversations = conversations;
        this.mentions = mentions;
        this.attachments = attachments;
        this.library = library;
        this.preferences = preferences;
    }

    @GetMapping("/conversations")
    public ApiResponse<List<Map<String, Object>>> list(HttpServletRequest request, @RequestParam(defaultValue = "false") boolean archived,
                                                       @RequestParam(required = false) String query, @RequestParam(defaultValue = "50") int limit) {
        Principal who = CurrentUser.of(request);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Conversation c : conversations.list(who, archived, query, limit)) {
            out.add(Views.conversation(c));
        }
        return ApiResponse.ok("Conversations", out);
    }

    @PostMapping("/conversations")
    public ApiResponse<Map<String, Object>> create(HttpServletRequest request, @RequestBody(required = false) NewConversation body) {
        Conversation c = conversations.create(CurrentUser.of(request), body == null ? null : body.title());
        return ApiResponse.ok("Created", Views.conversation(c));
    }

    @GetMapping("/conversations/{id}")
    public ApiResponse<Map<String, Object>> get(HttpServletRequest request, @PathVariable String id) {
        return ApiResponse.ok("Conversation", Views.conversation(conversations.owned(CurrentUser.of(request), id)));
    }

    @PatchMapping("/conversations/{id}")
    public ApiResponse<Map<String, Object>> edit(HttpServletRequest request, @PathVariable String id, @RequestBody Edit body) {
        Principal who = CurrentUser.of(request);
        Conversation c = conversations.owned(who, id);
        if (body.title() != null) {
            c = conversations.rename(who, id, body.title());
        }
        if (body.pinned() != null) {
            c = conversations.pin(who, id, body.pinned());
        }
        if (body.archived() != null) {
            c = conversations.archive(who, id, body.archived());
        }
        return ApiResponse.ok("Saved", Views.conversation(c));
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> delete(HttpServletRequest request, @PathVariable String id) {
        conversations.delete(CurrentUser.of(request), id);
        return ApiResponse.ok("Deleted", null);
    }

    /** The messages of a chat. With [since] (an ISO time) only the ones that changed after it, which is how the app follows a run. */
    @GetMapping("/conversations/{id}/messages")
    public ApiResponse<Map<String, Object>> messages(HttpServletRequest request, @PathVariable String id, @RequestParam(required = false) String since) {
        Principal who = CurrentUser.of(request);
        Instant from = null;
        if (!Text.blank(since)) {
            try {
                from = Instant.parse(since.trim());
            } catch (DateTimeParseException e) {
                throw AiException.badRequest("since must be an ISO time such as 2026-10-10T08:00:00Z.");
            }
        }
        Instant asked = Instant.now();
        List<ChatMessage> list = conversations.messages(who, id, from);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ChatMessage m : list) {
            out.add(Views.message(m));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("conversation", Views.conversation(conversations.owned(who, id)));
        body.put("messages", out);
        // The next poll starts a little before now, so a message saved while this answer was being built is not missed.
        body.put("serverTime", asked.minusSeconds(2).toString());
        return ApiResponse.ok("Messages", body);
    }

    @PostMapping("/chat")
    public ApiResponse<Map<String, Object>> chat(HttpServletRequest request, @RequestBody Chat body) {
        Principal who = CurrentUser.of(request);
        AgentService.Sent sent = agent.send(who, body.conversationId(), body.text(), body.attachmentIds(), body.mentions(), request.getHeader("X-Timezone"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("conversation", Views.conversation(sent.conversation()));
        out.put("message", Views.message(sent.message()));
        return ApiResponse.ok("Sent", out);
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/decisions")
    public ApiResponse<Map<String, Object>> decide(HttpServletRequest request, @PathVariable String id, @PathVariable String messageId, @RequestBody Decisions body) {
        ChatMessage m = agent.decide(CurrentUser.of(request), id, messageId, body.decisions(), request.getHeader("X-Timezone"));
        return ApiResponse.ok("Answered", Views.message(m));
    }

    @PostMapping("/conversations/{id}/stop")
    public ApiResponse<Map<String, Object>> stop(HttpServletRequest request, @PathVariable String id) {
        return ApiResponse.ok("Stopping", Views.conversation(agent.stop(CurrentUser.of(request), id)));
    }

    @PostMapping("/conversations/{id}/regenerate")
    public ApiResponse<Map<String, Object>> regenerate(HttpServletRequest request, @PathVariable String id) {
        return ApiResponse.ok("Asking again", Views.conversation(agent.regenerate(CurrentUser.of(request), id, request.getHeader("X-Timezone"))));
    }

    @PutMapping("/conversations/{id}/messages/{messageId}")
    public ApiResponse<Map<String, Object>> editMessage(HttpServletRequest request, @PathVariable String id, @PathVariable String messageId, @RequestBody NewText body) {
        return ApiResponse.ok("Asking again", Views.conversation(agent.edit(CurrentUser.of(request), id, messageId, body.text(), request.getHeader("X-Timezone"))));
    }

    @PutMapping("/conversations/{id}/messages/{messageId}/feedback")
    public ApiResponse<Map<String, Object>> feedback(HttpServletRequest request, @PathVariable String id, @PathVariable String messageId, @RequestBody Feedback body) {
        return ApiResponse.ok("Thanks", Views.message(agent.feedback(CurrentUser.of(request), id, messageId, body.value())));
    }

    @PostMapping("/attachments")
    public ApiResponse<Map<String, Object>> upload(HttpServletRequest request, @RequestParam MultipartFile file) throws IOException {
        Attachment a = attachments.store(CurrentUser.of(request), file.getOriginalFilename(), file.getContentType(), file.getBytes());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", a.id);
        out.put("name", a.name);
        out.put("contentType", a.contentType);
        out.put("size", a.size);
        out.put("image", a.isImage());
        return ApiResponse.ok("Attached", out);
    }

    @GetMapping("/mentions")
    public ApiResponse<List<Map<String, Object>>> suggest(HttpServletRequest request, @RequestParam(defaultValue = "") String query) {
        return ApiResponse.ok("Suggestions", mentions.suggest(CurrentUser.of(request), query));
    }

    @GetMapping("/reports")
    public ApiResponse<List<Map<String, Object>>> reports(HttpServletRequest request, @RequestParam(defaultValue = "50") int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Report r : library.reports(CurrentUser.of(request).owner(), limit)) {
            out.add(Views.report(r, false));
        }
        return ApiResponse.ok("Reports", out);
    }

    @GetMapping("/reports/{id}")
    public ApiResponse<Map<String, Object>> report(HttpServletRequest request, @PathVariable String id) {
        return ApiResponse.ok("Report", Views.report(ownedReport(request, id), true));
    }

    @GetMapping("/reports/{id}/download")
    public ResponseEntity<byte[]> download(HttpServletRequest request, @PathVariable String id) {
        Report r = ownedReport(request, id);
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.parseMediaType(CreateReportTool.contentType(r.format)));
        h.setContentDisposition(ContentDisposition.attachment().filename(r.filename, StandardCharsets.UTF_8).build());
        h.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(h).body(ReportFiles.bytesOf(r));
    }

    /** The person's own AI settings, the same on every device. */
    @GetMapping("/preferences")
    public ApiResponse<Map<String, Object>> preferences(HttpServletRequest request) {
        return ApiResponse.ok("Settings", preferences.view(preferences.get(CurrentUser.of(request).owner())));
    }

    /** Changes only the settings that are sent. */
    @PutMapping("/preferences")
    public ApiResponse<Map<String, Object>> savePreferences(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok("Saved", preferences.view(preferences.update(CurrentUser.of(request).owner(), body)));
    }

    /** Back to the defaults. */
    @DeleteMapping("/preferences")
    public ApiResponse<Map<String, Object>> resetPreferences(HttpServletRequest request) {
        String owner = CurrentUser.of(request).owner();
        preferences.reset(owner);
        return ApiResponse.ok("Settings reset", preferences.view(preferences.get(owner)));
    }

    @DeleteMapping("/reports/{id}")
    public ApiResponse<Void> deleteReport(HttpServletRequest request, @PathVariable String id) {
        library.deleteReport(ownedReport(request, id).id);
        return ApiResponse.ok("Deleted", null);
    }

    private Report ownedReport(HttpServletRequest request, String id) {
        Principal who = CurrentUser.of(request);
        return library.report(id).filter(r -> who.owner().equals(r.userId)).orElseThrow(() -> AiException.notFound("That report does not exist."));
    }
}
