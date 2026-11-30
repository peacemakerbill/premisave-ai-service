package com.premisave.ai.catalog;

import com.premisave.ai.util.Js;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What the agent knows about every endpoint of every service. The files are written by tool/scan_services.py, which reads the
 * controllers of each repository, and are built into the jar. Set AI_CATALOG_DIR to a folder with newer files and reload
 * them with POST /admin/ai/catalog/reload, with no rebuild.
 */
@Component
public class ApiCatalog {

    private static final Logger log = LoggerFactory.getLogger(ApiCatalog.class);
    private static final Pattern WORDS = Pattern.compile("[^a-z0-9]+");

    private final Path directory;
    private volatile List<ServiceInfo> services = List.of();
    private volatile List<Endpoint> endpoints = List.of();

    @Autowired
    ApiCatalog(@Value("${ai.catalog-dir:}") String directory) {
        this(directory == null || directory.isBlank() ? null : Path.of(directory));
    }

    public ApiCatalog(Path directory) {
        this.directory = directory;
        reload();
    }

    /** Reads the catalogue again and says how many endpoints it holds. */
    public final synchronized int reload() {
        List<ServiceInfo> svc = new ArrayList<>();
        List<Endpoint> all = new ArrayList<>();
        try {
            String index = read("services.json");
            JsonNode list = index == null ? null : Js.parseOrNull(index);
            if (list != null && list.isArray()) {
                for (int i = 0; i < list.size(); i++) {
                    String id = Js.str(list.get(i), "service");
                    String doc = read(id + ".json");
                    JsonNode j = doc == null ? null : Js.parseOrNull(doc);
                    if (j == null) {
                        continue;
                    }
                    int before = all.size();
                    JsonNode eps = j.path("endpoints");
                    for (int e = 0; e < eps.size(); e++) {
                        all.add(endpoint(id, eps.get(e)));
                    }
                    svc.add(new ServiceInfo(id, Js.str(j, "summary"), Js.str(j, "auth"), all.size() - before));
                }
            }
        } catch (IOException e) {
            log.warn("The API catalogue could not be read: {}", e.getMessage());
        }
        this.services = List.copyOf(svc);
        this.endpoints = List.copyOf(all);
        log.info("API catalogue: {} services, {} endpoints{}", svc.size(), all.size(), directory == null ? "" : " (from " + directory + ")");
        return all.size();
    }

    private String read(String name) throws IOException {
        if (directory != null && Files.isRegularFile(directory.resolve(name))) {
            return Files.readString(directory.resolve(name), StandardCharsets.UTF_8);
        }
        try (InputStream in = ApiCatalog.class.getResourceAsStream("/catalog/" + name)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Endpoint endpoint(String service, JsonNode e) {
        List<String> vars = new ArrayList<>();
        for (int i = 0; i < e.path("pathVariables").size(); i++) {
            vars.add(Js.str(e.path("pathVariables").get(i)));
        }
        List<Endpoint.Param> query = new ArrayList<>();
        for (int i = 0; i < e.path("query").size(); i++) {
            JsonNode q = e.path("query").get(i);
            query.add(new Endpoint.Param(Js.str(q, "name"), Js.str(q, "type"), Js.bool(q, "required", false), Js.str(q, "default")));
        }
        List<Endpoint.Field> fields = new ArrayList<>();
        JsonNode body = e.path("body");
        for (int i = 0; i < body.path("fields").size(); i++) {
            JsonNode f = body.path("fields").get(i);
            fields.add(new Endpoint.Field(Js.str(f, "name"), Js.str(f, "type"), Js.bool(f, "required", false)));
        }
        return new Endpoint(service, Js.str(e, "method"), Js.str(e, "path"), Js.str(e, "summary"), Js.str(e, "access"), vars, query,
                Js.str(body, "type"), fields, e.path("multipart").isArray() && e.path("multipart").size() > 0, Js.str(e, "controller"));
    }

    public List<ServiceInfo> services() {
        return services;
    }

    public Optional<ServiceInfo> service(String id) {
        return services.stream().filter(s -> s.id().equals(id)).findFirst();
    }

    public int size() {
        return endpoints.size();
    }

    public List<Endpoint> endpointsOf(String service) {
        return endpoints.stream().filter(e -> e.service().equals(service)).toList();
    }

    private static final java.util.Set<String> STOP = java.util.Set.of("a", "an", "the", "to", "of", "for", "in", "on", "at", "by", "with", "and", "or", "my", "me",
            "i", "it", "is", "are", "be", "can", "do", "how", "what", "please", "another", "other", "some", "all", "from", "into", "this", "that", "want", "need");

    /** Words people use for what the endpoints call something else. Each word stands for itself first and for these second. */
    private static final Map<String, List<String>> SYNONYMS = Map.ofEntries(
            Map.entry("send", List.of("transfer", "pay", "payment")),
            Map.entry("pay", List.of("payment", "transfer")),
            Map.entry("money", List.of("wallet", "fund", "amount", "cash")),
            Map.entry("fund", List.of("wallet", "money", "deposit")),
            Map.entry("cash", List.of("wallet", "money")),
            Map.entry("balance", List.of("wallet")),
            Map.entry("history", List.of("transaction", "statement")),
            Map.entry("withdraw", List.of("payout", "disbursement")),
            Map.entry("refund", List.of("reversal")),
            Map.entry("delete", List.of("remove")),
            Map.entry("remove", List.of("delete")),
            Map.entry("create", List.of("add", "new", "register")),
            Map.entry("add", List.of("create", "new")),
            Map.entry("update", List.of("edit", "change", "modify")),
            Map.entry("edit", List.of("update", "change")),
            Map.entry("change", List.of("update", "edit")),
            Map.entry("tenant", List.of("lease", "renter")),
            Map.entry("rent", List.of("lease", "tenant")),
            Map.entry("email", List.of("mail", "notification")),
            Map.entry("message", List.of("chat")),
            Map.entry("chat", List.of("message", "conversation")),
            Map.entry("photo", List.of("image", "picture", "media")),
            Map.entry("picture", List.of("photo", "image", "media")),
            Map.entry("image", List.of("photo", "picture", "media")),
            Map.entry("report", List.of("summary", "statement", "export")),
            Map.entry("house", List.of("listing", "property", "unit")),
            Map.entry("home", List.of("listing", "property")),
            Map.entry("people", List.of("user", "account")),
            Map.entry("person", List.of("user", "account")),
            Map.entry("profile", List.of("user", "account")));

    /**
     * The endpoints that best match what someone is looking for, best first. Small words (to, the, my) are ignored. A word counts
     * for what it is and, a little less, for the words people use in its place (send for transfer, money for wallet). Words in
     * the path count most, then the description, field names and controller; an endpoint named after the word (the last part of
     * its path) ranks first, one that matches more of the words ranks above one that matches few, and internal endpoints rank last.
     * A plural and its singular are the same word.
     */
    public List<Endpoint> search(String query, String service, String method, int limit) {
        List<String> words = new ArrayList<>();
        for (String w : WORDS.split(Text.lower(query))) {
            if (w.length() > 1 && !STOP.contains(w)) {
                words.add(stem(w));
            }
        }
        Map<Endpoint, Integer> scores = new LinkedHashMap<>();
        for (Endpoint e : endpoints) {
            if (!Text.blank(service) && !e.service().equals(Text.lower(service))) {
                continue;
            }
            if (!Text.blank(method) && !e.method().equalsIgnoreCase(method.trim())) {
                continue;
            }
            if (words.isEmpty()) {
                scores.put(e, 1);
                continue;
            }
            Haystack h = Haystack.of(e);
            int score = 0;
            int matched = 0;
            for (String w : words) {
                int best = termScore(h, w, false);
                for (String alt : SYNONYMS.getOrDefault(w, List.of())) {
                    best = Math.max(best, termScore(h, alt, true));
                }
                if (best > 0) {
                    matched++;
                    score += best;
                }
            }
            if (matched > 0) {
                int total = score + matched * 4;
                if (e.path().startsWith("/internal/")) {
                    total -= 12;
                }
                scores.put(e, total);
            }
        }
        return scores.entrySet().stream()
                .sorted(Map.Entry.<Endpoint, Integer>comparingByValue().reversed().thenComparing(en -> en.getKey().path().length()))
                .limit(Math.max(1, limit))
                .map(Map.Entry::getKey)
                .toList();
    }

    private static int termScore(Haystack h, String term, boolean synonym) {
        int s = 0;
        if (h.segments.contains(term)) {
            s += synonym ? 4 : 6;
            if (!h.segments.isEmpty() && h.segments.get(h.segments.size() - 1).equals(term)) {
                s += synonym ? 3 : 6;
            }
        } else if (h.path.contains(term)) {
            s += synonym ? 2 : 3;
        }
        if (h.summary.contains(term)) {
            s += synonym ? 1 : 2;
        }
        if (h.fields.contains(term)) {
            s += 1;
        }
        if (h.controller.contains(term)) {
            s += 1;
        }
        return s;
    }

    private record Haystack(List<String> segments, String path, String summary, String fields, String controller) {

        static Haystack of(Endpoint e) {
            List<String> segs = new ArrayList<>();
            for (String s : WORDS.split(e.path().toLowerCase(Locale.ROOT))) {
                if (!s.isEmpty()) {
                    segs.add(stem(s));
                }
            }
            StringBuilder fields = new StringBuilder();
            for (Endpoint.Field f : e.bodyFields()) {
                fields.append(f.name().toLowerCase(Locale.ROOT)).append(' ');
            }
            for (Endpoint.Param p : e.query()) {
                fields.append(p.name().toLowerCase(Locale.ROOT)).append(' ');
            }
            return new Haystack(segs, e.path().toLowerCase(Locale.ROOT), e.summary().toLowerCase(Locale.ROOT), fields.toString(), e.controller().toLowerCase(Locale.ROOT));
        }
    }

    private static String stem(String w) {
        if (w.length() > 4 && w.endsWith("ies")) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.length() > 3 && w.endsWith("s") && !w.endsWith("ss")) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    /** The endpoint a real path belongs to: a template such as /wallet/{id} matches /wallet/abc. An exact path wins. */
    public Optional<Endpoint> find(String service, String method, String path) {
        String p = path == null ? "" : path;
        int q = p.indexOf('?');
        if (q >= 0) {
            p = p.substring(0, q);
        }
        if (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        Endpoint template = null;
        for (Endpoint e : endpoints) {
            if (!e.service().equals(service) || !e.method().equalsIgnoreCase(method)) {
                continue;
            }
            if (e.path().equals(p)) {
                return Optional.of(e);
            }
            if (template == null && matchesTemplate(e.path(), p)) {
                template = e;
            }
        }
        return Optional.ofNullable(template);
    }

    static boolean matchesTemplate(String template, String path) {
        String[] t = template.split("/");
        String[] a = path.split("/");
        if (t.length != a.length) {
            return false;
        }
        for (int i = 0; i < t.length; i++) {
            boolean variable = t[i].startsWith("{") && t[i].endsWith("}");
            if (!variable && !t[i].equals(a[i])) {
                return false;
            }
        }
        return true;
    }

    public static Comparator<Endpoint> byPath() {
        return Comparator.comparing(Endpoint::path).thenComparing(Endpoint::method);
    }
}
