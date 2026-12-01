package com.premisave.ai.tools;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.security.Redactor;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.List;

/** Calls an endpoint of a Premisave service as the signed in person. This is how the agent does almost everything. */
@Component
public class CallApiTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(CallApiTool.class);

    private final ApiCatalog catalog;
    private final ServiceGateway gateway;
    private final ToolPolicy policy;
    private final SettingsService settings;
    private final LibraryStore library;

    public CallApiTool(ApiCatalog catalog, ServiceGateway gateway, ToolPolicy policy, SettingsService settings, LibraryStore library) {
        this.catalog = catalog;
        this.gateway = gateway;
        this.policy = policy;
        this.settings = settings;
        this.library = library;
    }

    @Override
    public String name() {
        return "call_api";
    }

    @Override
    public String description() {
        return "Call one endpoint of a Premisave service as the signed in person, with their own permissions. Find the endpoint with search_api and read its "
                + "fields with describe_api first. Use path_params for {placeholders}, query for filters and paging, body for the JSON the endpoint takes. "
                + "Changes (anything but GET) may need the person's approval, which the system asks for. Answers can be long: ask for small pages.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .choice("service", "Which service.", ServiceRegistry.IDS, true)
                .choice("method", "HTTP method.", List.of("GET", "POST", "PUT", "PATCH", "DELETE"), true)
                .string("path", "The path on that service, for example /wallet/transfer or /listings/{id}. Placeholders are filled from path_params.", true)
                .map("path_params", "Values for the {placeholders} in path.", false)
                .map("query", "Query string parameters, for example {\"page\":0,\"size\":20}.", false)
                .map("body", "JSON body for POST, PUT and PATCH.", false)
                .build();
    }

    @Override
    public boolean enabled(SettingsService s) {
        return s.flag(SettingsCatalog.TOOL_API);
    }

    @Override
    public Risk risk(JsonNode input) {
        ApiRequest r = ApiRequest.parse(input);
        return r.error() != null ? Risk.READ : policy.classify(r.method(), r.path());
    }

    @Override
    public String summary(JsonNode input) {
        ApiRequest r = ApiRequest.parse(input);
        return r.error() != null ? "Call " + Text.clip(Js.write(input), 200) : r.describe();
    }

    @Override
    public String refusal(JsonNode input) {
        ApiRequest r = ApiRequest.parse(input);
        if (r.error() != null) {
            return r.error();
        }
        return policy.blockedReason(r.method(), r.path(), policy.classify(r.method(), r.path()));
    }

    @Override
    public ToolResult run(ToolContext ctx, JsonNode input) {
        ApiRequest r = ApiRequest.parse(input);
        if (r.error() != null) {
            return ToolResult.fail(r.error());
        }
        Risk risk = policy.classify(r.method(), r.path());
        String blocked = policy.blockedReason(r.method(), r.path(), risk);
        if (blocked != null) {
            return ToolResult.fail(blocked);
        }
        if (catalog.size() > 0 && catalog.find(r.service(), r.method(), r.path()).map(e -> e.multipart()).orElse(false)) {
            return ToolResult.fail("This endpoint takes a file upload, which the agent cannot send. Ask the person to do it in the app.");
        }
        long started = System.currentTimeMillis();
        AuditEntry audit = entry(ctx, r, risk);
        try {
            ServiceGateway.Reply reply = gateway.call(ctx.principal(), r.service(), r.method(), r.path(), r.query(), r.body());
            audit.status = reply.status();
            audit.ok = reply.ok();
            if (!reply.ok()) {
                audit.error = Redactor.text(Text.clip(reply.body(), 300));
            }
            return ToolResult.ok(format(reply, r));
        } catch (ServiceGateway.GatewayException e) {
            audit.error = e.getMessage();
            return ToolResult.fail(e.getMessage());
        } finally {
            audit.durationMs = System.currentTimeMillis() - started;
            try {
                library.save(audit);
            } catch (RuntimeException e) {
                log.warn("Could not write the audit entry: {}", e.getMessage());
            }
        }
    }

    private AuditEntry entry(ToolContext ctx, ApiRequest r, Risk risk) {
        AuditEntry a = new AuditEntry();
        a.id = Ids.uuid();
        a.userId = ctx.principal().owner();
        a.email = ctx.principal().email();
        a.conversationId = ctx.conversationId();
        a.tool = name();
        a.service = r.service();
        a.method = r.method();
        a.path = r.path();
        a.risk = risk.name();
        a.approvedBy = ctx.approvedBy();
        a.summary = Redactor.text(Text.clip(r.describe(), 900));
        a.createdAt = Instant.now();
        return a;
    }

    private String format(ServiceGateway.Reply reply, ApiRequest r) {
        int max = Math.max(1000, settings.integer(SettingsCatalog.RESULT_CHARS, 12000));
        ObjectNode out = Js.object();
        out.put("status", reply.status());
        out.put("ok", reply.ok());
        String body = reply.body();
        JsonNode json = body.length() <= max ? Js.parseOrNull(body) : null;
        if (body.isBlank()) {
            out.put("body", "");
        } else if (json != null) {
            out.set("body", json);
        } else if (body.length() > max) {
            out.put("truncated", true);
            out.put("totalChars", body.length());
            out.put("body", body.substring(0, max));
            out.put("hint", "The answer was cut. Ask for less: add filters, a smaller size, or a date range.");
        } else {
            out.put("body", body);
        }
        if (reply.status() == 401) {
            out.put("hint", "The token was refused. The person may need to sign in again.");
        } else if (reply.status() == 403) {
            out.put("hint", "This account is not allowed to do that. Say so, and do not try to get around it.");
        } else if (reply.status() == 404 && catalog.find(r.service(), r.method(), r.path()).isEmpty()) {
            out.put("hint", "That endpoint is not in the catalogue. Use search_api to find the right path.");
        }
        return Js.write(out);
    }
}
