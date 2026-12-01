package com.premisave.ai.web;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.Endpoint;
import com.premisave.ai.catalog.ServiceInfo;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.llm.ProviderRouter;
import com.premisave.ai.security.CurrentUser;
import com.premisave.ai.security.Principal;
import com.premisave.ai.security.TokenVerifier;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.tools.Tool;
import com.premisave.ai.tools.ServiceGateway;
import com.premisave.ai.tools.ToolRegistry;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.ApiResponse;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@RestController
@RequestMapping("/api/ai")
public class StatusController {

    private final ProviderRouter router;
    private final SettingsService settings;
    private final ToolRegistry tools;
    private final ApiCatalog catalog;
    private final ServiceGateway gateway;
    private final TokenVerifier verifier;
    private final Executor executor;

    public StatusController(ProviderRouter router, SettingsService settings, ToolRegistry tools, ApiCatalog catalog, ServiceGateway gateway,
                            TokenVerifier verifier, @Qualifier("aiExecutor") Executor executor) {
        this.router = router;
        this.settings = settings;
        this.tools = tools;
        this.catalog = catalog;
        this.gateway = gateway;
        this.verifier = verifier;
        this.executor = executor;
    }

    /**
     * What the app needs to draw its screens. A person gets only what they need: whether Premisave AI is on and ready, who they are signed in as,
     * and whether they are an administrator. Which company's model answers, which tools exist, which services and how many endpoints are behind
     * it, are shown to administrators only.
     */
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(HttpServletRequest request) {
        Principal who = CurrentUser.of(request);
        boolean admin = who.isAdmin(verifier.adminRoles());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", settings.flag(SettingsCatalog.ENABLED));
        m.put("ready", router.order().stream().anyMatch(router::configured));
        Map<String, Object> me = new LinkedHashMap<>();
        me.put("kind", who.kind().name());
        me.put("email", who.email());
        me.put("role", who.role());
        me.put("admin", admin);
        me.put("developerConnected", who.reaches("developer"));
        m.put("me", me);
        if (!admin) {
            return ApiResponse.ok("Status", m);
        }
        ProviderId active = router.active();
        m.put("provider", active.name());
        m.put("providerLabel", active.label());
        m.put("model", settings.get(active.settingKey("model")));
        List<Map<String, Object>> providers = new ArrayList<>();
        for (ProviderId p : ProviderId.values()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", p.name());
            o.put("label", p.label());
            o.put("configured", router.configured(p));
            o.put("model", settings.get(p.settingKey("model")));
            o.put("active", p == active);
            providers.add(o);
        }
        m.put("providers", providers);
        m.put("fallback", settings.flag(SettingsCatalog.FALLBACK));
        m.put("confirmMode", settings.get(SettingsCatalog.CONFIRM_MODE));
        m.put("allowMoney", settings.flag(SettingsCatalog.ALLOW_MONEY));
        List<Map<String, Object>> toolList = new ArrayList<>();
        for (Tool t : tools.enabled()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("name", t.name());
            o.put("description", t.description());
            toolList.add(o);
        }
        m.put("tools", toolList);
        List<Map<String, Object>> services = new ArrayList<>();
        for (ServiceInfo s : catalog.services()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", s.id());
            o.put("summary", s.summary());
            o.put("endpoints", s.endpoints());
            o.put("reachable", who.reaches(s.id()));
            services.add(o);
        }
        m.put("services", services);
        me.put("userId", who.userId());
        m.put("catalogEndpoints", catalog.size());
        return ApiResponse.ok("Status", m);
    }

    /** Pings each service this person can reach. Slow when a service is down (a few seconds), so it is separate from /status. */
    @GetMapping("/services/health")
    public ApiResponse<List<Map<String, Object>>> health(HttpServletRequest request) {
        Principal who = adminOnly(request);
        List<CompletableFuture<Map<String, Object>>> futures = new ArrayList<>();
        for (ServiceInfo s : catalog.services()) {
            if (!who.reaches(s.id())) {
                continue;
            }
            futures.add(CompletableFuture.supplyAsync(() -> {
                int code = gateway.ping(s.id());
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", s.id());
                o.put("up", code > 0);
                o.put("httpStatus", code);
                return o;
            }, executor));
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (CompletableFuture<Map<String, Object>> f : futures) {
            out.add(f.join());
        }
        return ApiResponse.ok("Health", out);
    }

    @GetMapping("/catalog/services")
    public ApiResponse<List<ServiceInfo>> catalogServices(HttpServletRequest request) {
        adminOnly(request);
        return ApiResponse.ok("Services", catalog.services());
    }

    @GetMapping("/catalog/search")
    public ApiResponse<List<Endpoint>> catalogSearch(HttpServletRequest request, @RequestParam(defaultValue = "") String query, @RequestParam(required = false) String service,
                                                     @RequestParam(required = false) String method, @RequestParam(defaultValue = "25") int limit) {
        adminOnly(request);
        return ApiResponse.ok("Endpoints", catalog.search(query, service, method, Math.max(1, Math.min(limit, 100))));
    }

    /** The endpoint catalogue and the service health are the map of the platform, so only administrators may read them. */
    private Principal adminOnly(HttpServletRequest request) {
        Principal who = CurrentUser.of(request);
        if (!who.isAdmin(verifier.adminRoles())) {
            throw AiException.forbidden("Only a Premisave administrator can do this.");
        }
        return who;
    }
}
