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

/** Everything the catalogue knows about one endpoint: its path variables, query parameters and the fields of its body. */
@Component
public class DescribeApiTool implements Tool {

    private final ApiCatalog catalog;

    public DescribeApiTool(ApiCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public String name() {
        return "describe_api";
    }

    @Override
    public String description() {
        return "Get the full details of one endpoint found with search_api: path variables, query parameters, the fields of the request body "
                + "(which are required) and who may call it. Always do this before a POST, PUT or PATCH so the body is right.";
    }

    @Override
    public JsonNode schema() {
        return Schemas.object()
                .choice("service", "The service.", ServiceRegistry.IDS, true)
                .choice("method", "HTTP method.", List.of("GET", "POST", "PUT", "PATCH", "DELETE"), true)
                .string("path", "The path exactly as search_api gave it, with its {placeholders}.", true)
                .build();
    }

    @Override
    public ToolResult run(ToolContext ctx, JsonNode input) {
        String service = Text.lower(Js.str(input, "service"));
        Endpoint e = catalog.find(service, Text.upper(Js.str(input, "method")), Js.str(input, "path")).orElse(null);
        if (e == null) {
            return ToolResult.fail("No such endpoint in the catalogue. Use search_api to find the right path.");
        }
        ObjectNode o = Js.object();
        o.put("service", e.service());
        o.put("method", e.method());
        o.put("path", e.path());
        if (!e.summary().isEmpty()) {
            o.put("summary", e.summary());
        }
        if (!e.access().isEmpty()) {
            o.put("access", e.access());
        }
        if (!e.pathVariables().isEmpty()) {
            ArrayNode a = o.putArray("path_params");
            e.pathVariables().forEach(a::add);
        }
        if (!e.query().isEmpty()) {
            ArrayNode a = o.putArray("query");
            for (Endpoint.Param p : e.query()) {
                ObjectNode q = a.addObject();
                q.put("name", p.name());
                q.put("type", p.type());
                q.put("required", p.required());
                if (!p.defaultValue().isEmpty()) {
                    q.put("default", p.defaultValue());
                }
            }
        }
        if (!e.bodyType().isEmpty()) {
            ObjectNode b = o.putObject("body");
            b.put("type", e.bodyType());
            ArrayNode f = b.putArray("fields");
            for (Endpoint.Field field : e.bodyFields()) {
                ObjectNode x = f.addObject();
                x.put("name", field.name());
                x.put("type", field.type());
                x.put("required", field.required());
            }
            if (e.bodyFields().isEmpty()) {
                b.put("note", "The fields of this body are not in the catalogue. Send what the person gave you and read the error if it is refused.");
            }
        }
        if (e.multipart()) {
            o.put("note", "This endpoint takes a file upload, which the agent cannot send.");
        }
        return ToolResult.ok(Js.write(o));
    }
}
