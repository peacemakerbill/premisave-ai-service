package com.premisave.ai.tools;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.Endpoint;
import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/** Looks through the endpoints of every service for the ones that do what the person asked. */
@Component
public class SearchApiTool implements Tool {

    private final ApiCatalog catalog;
    private final ToolPolicy policy;

    public SearchApiTool(ApiCatalog catalog, ToolPolicy policy) {
        this.catalog = catalog;
        this.policy = policy;
    }

    @Override
    public String name() {
        return "search_api";
    }

    @Override
    public String description() {
        return "Search the endpoints of all Premisave services by words, for example \"send money wallet\" or \"unpaid rent\". Returns the best matches with "
                + "their service, method, path and a short description. Narrow it with service or method. Then use describe_api for the fields.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .string("query", "What you want to do or find, in a few words.", true)
                .choice("service", "Search only this service.", ServiceRegistry.IDS, false)
                .choice("method", "Only this HTTP method.", List.of("GET", "POST", "PUT", "PATCH", "DELETE"), false)
                .integer("limit", "How many matches, up to 25. Default 10.", false)
                .build();
    }

    @Override
    public ToolResult run(ToolContext ctx, JsonNode input) {
        String query = Js.str(input, "query");
        if (query.isBlank()) {
            return ToolResult.fail("query is required.");
        }
        int limit = Math.min(25, Math.max(1, Js.integer(input, "limit", 10)));
        // Ask for more than needed: endpoints this person cannot reach, or that are blocked, are left out of the answer.
        List<Endpoint> found = catalog.search(query, Js.str(input, "service"), Js.str(input, "method"), limit * 6);
        ArrayNode list = Js.array();
        for (Endpoint e : found) {
            if (list.size() >= limit) {
                break;
            }
            if (!ctx.principal().reaches(e.service()) || policy.blockedReason(e.method(), e.path(), policy.classify(e.method(), e.path())) != null) {
                continue;
            }
            ObjectNode o = list.addObject();
            o.put("service", e.service());
            o.put("method", e.method());
            o.put("path", e.path());
            if (!e.summary().isEmpty()) {
                o.put("summary", Text.clip(e.summary(), 160));
            }
            if (!e.access().isEmpty()) {
                o.put("access", e.access());
            }
        }
        ObjectNode out = Js.object();
        out.put("matches", list.size());
        out.set("endpoints", list);
        if (list.size() == 0) {
            out.put("hint", "Nothing matched. Try other words, or list_services to see what each service covers.");
        }
        return ToolResult.ok(Js.write(out));
    }
}
