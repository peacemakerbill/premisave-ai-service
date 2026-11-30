package com.premisave.ai.catalog;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Where each Premisave service runs. The addresses come from .env (AUTH_SERVICE_URL and the others) and need a restart to change. */
@Component
public class ServiceRegistry {

    public static final List<String> IDS = List.of("auth", "messenger", "listing", "wallet", "property", "c2b", "developer");

    private final Environment env;

    public ServiceRegistry(Environment env) {
        this.env = env;
    }

    public List<String> ids() {
        return IDS;
    }

    public Optional<String> url(String service) {
        String v = env.getProperty("ai.services." + service + ".url");
        if (v == null || v.isBlank()) {
            return Optional.empty();
        }
        String u = v.trim();
        return Optional.of(u.endsWith("/") ? u.substring(0, u.length() - 1) : u);
    }
}
