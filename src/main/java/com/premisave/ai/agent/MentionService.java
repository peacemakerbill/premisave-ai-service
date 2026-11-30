package com.premisave.ai.agent;

import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.ServiceInfo;
import com.premisave.ai.model.Report;
import com.premisave.ai.security.Principal;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.tools.ServiceGateway;
import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the @ popup offers while the person types: services, their own reports, and people (found through the messenger service, as the person). */
@Service
public class MentionService {

    private static final Logger log = LoggerFactory.getLogger(MentionService.class);

    private final ApiCatalog catalog;
    private final LibraryStore library;
    private final ServiceGateway gateway;

    public MentionService(ApiCatalog catalog, LibraryStore library, ServiceGateway gateway) {
        this.catalog = catalog;
        this.library = library;
        this.gateway = gateway;
    }

    public List<Map<String, Object>> suggest(Principal who, String query) {
        String q = Text.lower(query);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ServiceInfo s : catalog.services()) {
            if (who.reaches(s.id()) && (q.isEmpty() || s.id().startsWith(q) || s.id().contains(q))) {
                out.add(item("SERVICE", s.id(), s.id(), null, s.summary(), null));
            }
        }
        for (Report r : library.reports(who.owner(), 50)) {
            if (q.isEmpty() || Text.lower(r.title).contains(q)) {
                out.add(item("REPORT", r.id, r.title, null, "Report, " + r.format, null));
                if (out.stream().filter(m -> "REPORT".equals(m.get("kind"))).count() >= 4) {
                    break;
                }
            }
        }
        if (q.length() >= 2 && who.reaches("messenger")) {
            out.addAll(people(who, query.trim()));
        }
        return out;
    }

    private List<Map<String, Object>> people(Principal who, String q) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            ServiceGateway.Reply r = gateway.call(who, "messenger", "GET", "/api/users/search", Map.of("query", q), null);
            if (!r.ok()) {
                return out;
            }
            JsonNode body = Js.parseOrNull(r.body());
            JsonNode list = body != null && body.isArray() ? body : (body == null ? null : body.path("data"));
            if (list == null || !list.isArray()) {
                return out;
            }
            for (JsonNode u : list) {
                if (out.size() >= 8) {
                    break;
                }
                String id = Js.str(u, "id");
                if (id.isEmpty()) {
                    continue;
                }
                String name = Js.str(u, "displayName");
                if (name.isEmpty()) {
                    name = (Js.str(u, "firstName") + " " + Js.str(u, "lastName")).trim();
                }
                if (name.isEmpty()) {
                    name = Js.str(u, "username");
                }
                String email = Js.str(u, "email");
                out.add(item("PERSON", id, name.isEmpty() ? email : name, email, email, Js.str(u, "profilePictureUrl")));
            }
        } catch (RuntimeException e) {
            log.debug("People search failed: {}", e.getMessage());
        }
        return out;
    }

    private static Map<String, Object> item(String kind, String id, String label, String email, String sub, String picture) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("id", id);
        m.put("label", label);
        m.put("email", email);
        m.put("sub", sub);
        m.put("picture", picture == null || picture.isEmpty() ? null : picture);
        return m;
    }
}
