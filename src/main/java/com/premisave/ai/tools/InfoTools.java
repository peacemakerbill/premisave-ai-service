package com.premisave.ai.tools;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.ServiceInfo;
import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.security.Principal;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Locale;

/** The small read only tools: which services exist, whether they are up, who is signed in and what time it is. */
public final class InfoTools {

    private InfoTools() {
    }

    @Component
    public static class ListServices implements Tool {

        private final ApiCatalog catalog;

        public ListServices(ApiCatalog catalog) {
            this.catalog = catalog;
        }

        @Override
        public String name() {
            return "list_services";
        }

        @Override
        public String description() {
            return "List the Premisave services, what each one does, how many endpoints it has and whether the signed in person can reach it.";
        }

        @Override
        public JsonNode schema() {
            return Schemas.object().build();
        }

        @Override
        public ToolResult run(ToolContext ctx, JsonNode input) {
            ArrayNode list = Js.array();
            for (ServiceInfo s : catalog.services()) {
                ObjectNode o = list.addObject();
                o.put("service", s.id());
                o.put("summary", s.summary());
                o.put("endpoints", s.endpoints());
                o.put("available", ctx.principal().reaches(s.id()));
                if (!ctx.principal().reaches(s.id())) {
                    o.put("needs", "developer".equals(s.id()) ? "a developer account token" : "a Premisave account");
                }
            }
            return ToolResult.ok(Js.write(list));
        }
    }

    @Component
    public static class ServiceStatus implements Tool {

        private final ServiceGateway gateway;
        private final ServiceRegistry registry;

        public ServiceStatus(ServiceGateway gateway, ServiceRegistry registry) {
            this.gateway = gateway;
            this.registry = registry;
        }

        @Override
        public String name() {
            return "service_status";
        }

        @Override
        public String description() {
            return "Check which Premisave services are running right now. Use it when a call fails with a connection error, or when asked about the platform's health.";
        }

        @Override
        public JsonNode schema() {
            return Schemas.object().build();
        }

        @Override
        public ToolResult run(ToolContext ctx, JsonNode input) {
            ArrayNode list = Js.array();
            for (String id : registry.ids()) {
                ObjectNode o = list.addObject();
                o.put("service", id);
                long t = System.currentTimeMillis();
                int status = gateway.ping(id);
                o.put("up", status > 0 && status < 500);
                o.put("httpStatus", Math.max(status, 0));
                o.put("millis", System.currentTimeMillis() - t);
                if (status < 0) {
                    o.put("note", "No address is set for this service.");
                }
            }
            return ToolResult.ok(Js.write(list));
        }
    }

    @Component
    public static class WhoAmI implements Tool {

        private final ServiceGateway gateway;

        public WhoAmI(ServiceGateway gateway) {
            this.gateway = gateway;
        }

        @Override
        public String name() {
            return "who_am_i";
        }

        @Override
        public String description() {
            return "Get the signed in person's own profile: name, email, role, phone and country. Use it when you need to know who you are acting for.";
        }

        @Override
        public JsonNode schema() {
            return Schemas.object().build();
        }

        @Override
        public ToolResult run(ToolContext ctx, JsonNode input) {
            Principal p = ctx.principal();
            ObjectNode out = Js.object();
            out.put("accountType", p.kind() == Principal.Kind.PREMISAVE ? "Premisave account" : "Developer account");
            out.put("userId", p.userId());
            if (!Text.blank(p.email())) {
                out.put("email", p.email());
            }
            out.put("role", p.role());
            out.put("developerAccountConnected", p.kind() == Principal.Kind.DEVELOPER || p.developerToken() != null);
            try {
                String service = p.kind() == Principal.Kind.PREMISAVE ? "auth" : "developer";
                String path = p.kind() == Principal.Kind.PREMISAVE ? "/profile/me" : "/api/v1/me";
                ServiceGateway.Reply r = gateway.call(p, service, "GET", path, null, null);
                JsonNode profile = Js.parseOrNull(r.body());
                if (r.ok() && profile != null) {
                    out.set("profile", profile.has("data") ? profile.get("data") : profile);
                }
            } catch (ServiceGateway.GatewayException e) {
                out.put("profileNote", e.getMessage());
            }
            return ToolResult.ok(Text.clip(Js.write(out), 6000));
        }
    }

    @Component
    public static class CurrentTime implements Tool {

        @Override
        public String name() {
            return "current_time";
        }

        @Override
        public String description() {
            return "Get the current date and time, optionally in another time zone. Use it for any date arithmetic, such as last month or this week, instead of guessing the date.";
        }

        @Override
        public JsonNode schema() {
            return Schemas.object().string("timezone", "An IANA name such as Africa/Nairobi. Default: the person's time zone.", false).build();
        }

        @Override
        public ToolResult run(ToolContext ctx, JsonNode input) {
            String zone = Js.str(input, "timezone");
            ZoneId id;
            try {
                id = ZoneId.of(zone.isBlank() ? ctx.timezone() : zone);
            } catch (RuntimeException e) {
                return ToolResult.fail("\"" + zone + "\" is not a time zone name.");
            }
            ZonedDateTime now = ZonedDateTime.now(id);
            ObjectNode o = Js.object();
            o.put("iso", now.toOffsetDateTime().toString());
            o.put("date", now.toLocalDate().toString());
            o.put("time", now.toLocalTime().withNano(0).toString());
            o.put("dayOfWeek", now.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
            o.put("timezone", id.getId());
            return ToolResult.ok(Js.write(o));
        }
    }
}
