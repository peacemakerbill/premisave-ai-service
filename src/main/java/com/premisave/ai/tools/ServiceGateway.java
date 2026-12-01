package com.premisave.ai.tools;

import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.llm.HttpTransport;
import com.premisave.ai.security.Principal;
import com.premisave.ai.util.Js;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Calls the other Premisave services as the person, with their own token. */
@Component
public class ServiceGateway {

    private static final Logger log = LoggerFactory.getLogger(ServiceGateway.class);

    /** What a service answered. [body] is the raw text. */
    public record Reply(int status, String contentType, String body) {
        public boolean ok() {
            return status / 100 == 2;
        }
    }

    /** Raised when a call could not be made at all (unknown service, no token, service down). */
    @SuppressWarnings("serial")
    public static class GatewayException extends RuntimeException {
        public GatewayException(String message) {
            super(message);
        }
    }

    private final ServiceRegistry registry;
    private final HttpTransport transport;

    public ServiceGateway(ServiceRegistry registry, HttpTransport transport) {
        this.registry = registry;
        this.transport = transport;
    }

    public Reply call(Principal who, String service, String method, String path, Map<String, String> query, JsonNode body) {
        String base = registry.url(service).orElseThrow(() -> unavailable(service, "no address is set"));
        String token = who.tokenFor(service);
        if (token == null) {
            throw new GatewayException(service.equals("developer")
                    ? "The developer service needs a developer account token. Sign in with a developer account, or bring its token along."
                    : "The " + service + " service needs a Premisave account, and you are signed in with a developer account.");
        }
        StringBuilder url = new StringBuilder(base).append(path);
        if (query != null && !query.isEmpty()) {
            url.append(path.contains("?") ? '&' : '?');
            boolean first = true;
            for (Map.Entry<String, String> e : query.entrySet()) {
                if (!first) {
                    url.append('&');
                }
                first = false;
                url.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
            }
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "premisave-ai-service");
        String payload = null;
        if (body != null && !body.isMissingNode() && !body.isNull() && !method.equals("GET") && !method.equals("DELETE")) {
            payload = Js.write(body);
            headers.put("Content-Type", "application/json");
        }
        try {
            HttpTransport.Result r = transport.send(method, url.toString(), headers, payload, Duration.ofSeconds(45));
            String type = r.header("content-type");
            return new Reply(r.status(), type == null ? "" : type, r.body() == null ? "" : r.body());
        } catch (IOException e) {
            throw unavailable(service, e.getMessage());
        }
    }

    /**
     * A service that cannot be reached. The person and the model are told only that it is not available: the address, the setting that holds it
     * and the network error stay in the log.
     */
    private static GatewayException unavailable(String service, String why) {
        log.warn("The {} service could not be reached: {}", service, why);
        return new GatewayException("The " + service + " service is not available right now. Tell the person to try again in a moment.");
    }

    /** A call that carries no token, used only for the console's sign in. The address must be one of the registered services. */
    public Reply anonymous(String service, String method, String path, JsonNode body, Map<String, String> extraHeaders) {
        String base = registry.url(service).orElseThrow(() -> unavailable(service, "no address is set"));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "premisave-ai-service");
        if (extraHeaders != null) {
            headers.putAll(extraHeaders);
        }
        String payload = null;
        if (body != null && !body.isMissingNode() && !body.isNull()) {
            payload = Js.write(body);
            headers.put("Content-Type", "application/json");
        }
        try {
            HttpTransport.Result r = transport.send(method, base + path, headers, payload, Duration.ofSeconds(30));
            String type = r.header("content-type");
            return new Reply(r.status(), type == null ? "" : type, r.body() == null ? "" : r.body());
        } catch (IOException e) {
            throw unavailable(service, e.getMessage());
        }
    }

    /** A cheap check that a service is up: any HTTP answer at all, even a refusal, means something is listening. */
    public int ping(String service) {
        String base = registry.url(service).orElse(null);
        if (base == null) {
            return -1;
        }
        for (String path : new String[] {"/actuator/health", "/health", "/"}) {
            try {
                HttpTransport.Result r = transport.send("GET", base + path, Map.of("Accept", "application/json"), null, Duration.ofSeconds(4));
                if (r.status() != 404 || path.equals("/")) {
                    return r.status();
                }
            } catch (IOException e) {
                return 0;
            }
        }
        return 0;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
