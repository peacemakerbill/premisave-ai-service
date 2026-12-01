package com.premisave.ai.web;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.llm.Llm;
import com.premisave.ai.llm.LlmException;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.llm.ProviderRouter;
import com.premisave.ai.mail.EmailComposer;
import com.premisave.ai.mail.EmailTemplates;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.security.CurrentUser;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.ChatStore;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.tools.Mailer;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.ApiResponse;
import com.premisave.ai.util.Text;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The administrator's side: which provider and keys the agent uses, how careful it is, the audit trail. The sign in check lets
 * only a Premisave administrator reach /admin/ai. Keys are accepted here and never sent back in the clear.
 */
@RestController
@RequestMapping("/admin/ai")
public class AdminController {

    public record Value(String value) {
    }

    /** [apiKey] and [model] let an administrator try a key before saving it. */
    public record Probe(String provider, String apiKey, String model) {
    }

    /** [to] is optional: the administrator's own address is used when it is empty. */
    public record MailProbe(String to) {
    }

    private final SettingsService settings;
    private final ProviderRouter router;
    private final ChatStore chats;
    private final LibraryStore library;
    private final ApiCatalog catalog;
    private final Mailer mailer;
    private final EmailComposer composer;

    public AdminController(SettingsService settings, ProviderRouter router, ChatStore chats, LibraryStore library, ApiCatalog catalog, Mailer mailer, EmailComposer composer) {
        this.mailer = mailer;
        this.composer = composer;
        this.settings = settings;
        this.router = router;
        this.chats = chats;
        this.library = library;
        this.catalog = catalog;
    }

    @GetMapping("/settings")
    public ApiResponse<List<Map<String, Object>>> settings() {
        return ApiResponse.ok("Settings", settings.view());
    }

    @PutMapping("/settings/{key}")
    public ApiResponse<Map<String, Object>> save(HttpServletRequest request, @PathVariable String key, @RequestBody Value body) {
        return ApiResponse.ok("Saved", settings.update(key, body.value(), CurrentUser.of(request).label()));
    }

    /** Puts back what .env says. */
    @DeleteMapping("/settings/{key}")
    public ApiResponse<Map<String, Object>> reset(HttpServletRequest request, @PathVariable String key) {
        return ApiResponse.ok("Reset", settings.reset(key, CurrentUser.of(request).label()));
    }

    /** Sends the test email, so a wrong mail login shows here and not in the middle of a chat. */
    @PostMapping("/email/test")
    public ApiResponse<Map<String, Object>> testEmail(HttpServletRequest request, @RequestBody(required = false) MailProbe body) {
        String to = body == null || Text.blank(body.to()) ? CurrentUser.of(request).email() : body.to().trim();
        Map<String, Object> out = new LinkedHashMap<>();
        if (!mailer.configured()) {
            out.put("ok", false);
            out.put("error", "No mail login is set. Add MAIL_USERNAME and MAIL_PASSWORD.");
            return ApiResponse.ok("Tested", out);
        }
        if (Text.blank(to) || !to.matches("^[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
            throw AiException.badRequest("Give an email address to send the test to.");
        }
        out.put("to", to);
        try {
            EmailTemplates.Rendered email = composer.test(to, mailer.from());
            mailer.send(new Mailer.Mail(null, List.of(to), "Premisave AI test email", email.html(), email.text(), List.of()));
            out.put("ok", true);
        } catch (Exception e) {
            out.put("ok", false);
            out.put("error", Redactor.text(Text.clip(String.valueOf(e.getMessage()), 300)));
        }
        return ApiResponse.ok("Tested", out);
    }

    @PostMapping("/test")
    public ApiResponse<Map<String, Object>> test(@RequestBody Probe body) {
        ProviderId id = provider(body.provider());
        Llm.Config config = router.config(id);
        if (!Text.blank(body.apiKey())) {
            config = config.withKey(body.apiKey().trim());
        }
        if (!Text.blank(body.model())) {
            config = config.withModel(body.model().trim());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", id.name());
        out.put("model", config.model());
        if (Text.blank(config.apiKey())) {
            out.put("ok", false);
            out.put("error", id.label() + " has no API key yet.");
            return ApiResponse.ok("Tested", out);
        }
        long started = System.currentTimeMillis();
        try {
            Llm.Request req = new Llm.Request("This is a connection test from Premisave AI.", List.of(Llm.Message.user("Reply with the single word OK.", List.of())), List.of());
            Llm.Response r = router.client(id).complete(config.withMaxTokens(64), req);
            out.put("ok", true);
            out.put("reply", Text.clip(Text.orEmpty(r.text()).trim(), 200));
            out.put("model", r.model());
        } catch (LlmException e) {
            out.put("ok", false);
            out.put("error", e.getMessage());
            out.put("kind", e.kind().name());
        }
        out.put("millis", System.currentTimeMillis() - started);
        return ApiResponse.ok("Tested", out);
    }

    @PostMapping("/models")
    public ApiResponse<Map<String, Object>> models(@RequestBody Probe body) {
        ProviderId id = provider(body.provider());
        Llm.Config config = router.config(id);
        if (!Text.blank(body.apiKey())) {
            config = config.withKey(body.apiKey().trim());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", id.name());
        if (Text.blank(config.apiKey())) {
            out.put("models", List.of());
            out.put("error", id.label() + " has no API key yet.");
            return ApiResponse.ok("Models", out);
        }
        try {
            out.put("models", router.client(id).models(config));
        } catch (LlmException e) {
            out.put("models", List.of());
            out.put("error", e.getMessage());
        }
        return ApiResponse.ok("Models", out);
    }

    @GetMapping("/audit")
    public ApiResponse<List<Map<String, Object>>> audit(@RequestParam(required = false) String userId, @RequestParam(defaultValue = "100") int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AuditEntry a : library.audit(userId, limit)) {
            out.add(Views.audit(a));
        }
        return ApiResponse.ok("Audit", out);
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("conversations", chats.countConversations());
        m.put("messages", chats.countMessages());
        m.put("auditEntries", library.countAudit());
        m.put("catalogEndpoints", catalog.size());
        m.put("provider", router.active().name());
        return ApiResponse.ok("Stats", m);
    }

    @PostMapping("/catalog/reload")
    public ApiResponse<Map<String, Object>> reload() {
        return ApiResponse.ok("Reloaded", Map.of("endpoints", catalog.reload()));
    }

    private static ProviderId provider(String name) {
        return ProviderId.parse(name).orElseThrow(() -> AiException.badRequest("Choose a provider: ANTHROPIC, DEEPSEEK or OPENAI."));
    }
}
