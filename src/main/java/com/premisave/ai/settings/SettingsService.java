package com.premisave.ai.settings;

import com.premisave.ai.util.AiException;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The settings in force. A value saved from the app wins over .env, and Reset puts .env back. The saved values are read from
 * the database at most every few seconds, so every running copy of the service follows a change within moments. When the
 * database cannot be read the last known values stay. Secrets are encrypted at rest and never leave this class in the clear
 * except through [get], which only the service itself calls: the views show a hint such as sk-a...wxyz.
 */
@Service
public class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);
    private static final long REFRESH_MS = 5_000;

    private final SettingStore store;
    private final SecretBox box;
    private final SettingsCatalog catalog;
    private final Environment env;

    private volatile Map<String, StoredSetting> saved = Map.of();
    private volatile long loadedAt;

    public SettingsService(SettingStore store, SecretBox box, SettingsCatalog catalog, Environment env) {
        this.store = store;
        this.box = box;
        this.catalog = catalog;
        this.env = env;
    }

    private Map<String, StoredSetting> snapshot() {
        long now = System.currentTimeMillis();
        if (now - loadedAt > REFRESH_MS) {
            try {
                Map<String, StoredSetting> fresh = new HashMap<>();
                for (StoredSetting s : store.all()) {
                    fresh.put(s.key, s);
                }
                saved = fresh;
            } catch (RuntimeException e) {
                log.warn("Saved settings could not be read, using the last known values: {}", e.getMessage());
            }
            loadedAt = now;
        }
        return saved;
    }

    /** Forget what was read, so the next call reads the database again. */
    public void refresh() {
        loadedAt = 0;
    }

    /** The value in force: the saved one (decrypted), otherwise the .env one, otherwise empty. */
    public String get(String key) {
        StoredSetting s = snapshot().get(key);
        if (s != null) {
            String v = s.secret ? box.decrypt(s.value) : s.value;
            if (v != null) {
                return v;
            }
        }
        String fromEnv = env.getProperty(key);
        return fromEnv == null ? "" : fromEnv.trim();
    }

    public boolean flag(String key) {
        String v = get(key);
        return v.isEmpty() || "true".equalsIgnoreCase(v);
    }

    public boolean flagOff(String key) {
        return !flag(key);
    }

    public int integer(String key, int fallback) {
        try {
            return Integer.parseInt(get(key).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public List<String> list(String key) {
        return Text.list(get(key));
    }

    public Double decimal(String key) {
        String v = get(key);
        if (v.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String source(String key) {
        StoredSetting s = snapshot().get(key);
        if (s != null) {
            return "DATABASE";
        }
        SettingDef def = catalog.find(key).orElse(null);
        if (def != null && def.envName() != null && !Text.blank(env.getProperty(def.envName()))) {
            return "ENV";
        }
        return "DEFAULT";
    }

    public List<Map<String, Object>> view() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (SettingDef def : catalog.all()) {
            out.add(viewOne(def));
        }
        return out;
    }

    public Map<String, Object> viewOne(String key) {
        return viewOne(def(key));
    }

    private Map<String, Object> viewOne(SettingDef def) {
        StoredSetting s = snapshot().get(def.key());
        String effective = get(def.key());
        String envRaw = env.getProperty(def.key());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", def.key());
        m.put("label", def.label());
        m.put("group", def.group());
        m.put("kind", def.kind().name().toLowerCase(Locale.ROOT));
        m.put("description", def.description());
        m.put("envName", def.envName());
        m.put("choices", def.choices());
        m.put("secret", def.secret());
        m.put("source", source(def.key()));
        m.put("overridden", s != null);
        if (def.secret()) {
            m.put("hasValue", !effective.isEmpty());
            m.put("value", Text.mask(effective));
            m.put("envValue", Text.mask(envRaw));
            if (s != null && box.decrypt(s.value) == null) {
                m.put("warning", "The saved key cannot be read with the current encryption key. Save it again.");
            }
        } else {
            m.put("value", effective);
            m.put("envValue", envRaw == null ? "" : envRaw);
        }
        m.put("updatedBy", s == null ? null : s.updatedBy);
        m.put("updatedAt", s == null || s.updatedAt == null ? null : s.updatedAt.toString());
        return m;
    }

    public Map<String, Object> update(String key, String raw, String actor) {
        SettingDef def = def(key);
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() && def.kind() != SettingDef.Kind.TEXT && def.kind() != SettingDef.Kind.LONG_TEXT) {
            throw AiException.badRequest("Type a value, or use Reset to go back to .env.");
        }
        value = validate(def, value);
        boolean secret = def.secret();
        store.save(new StoredSetting(key, secret ? box.encrypt(value) : value, secret, actor, Instant.now()));
        refresh();
        return viewOne(def);
    }

    public Map<String, Object> reset(String key, String actor) {
        SettingDef def = def(key);
        store.delete(key);
        refresh();
        log.info("Setting {} reset to .env by {}", key, actor);
        return viewOne(def);
    }

    private SettingDef def(String key) {
        return catalog.find(key).orElseThrow(() -> AiException.notFound("There is no setting called " + key + "."));
    }

    private static String validate(SettingDef def, String value) {
        switch (def.kind()) {
            case NUMBER -> {
                try {
                    if (Integer.parseInt(value) < 0) {
                        throw AiException.badRequest(def.label() + " cannot be negative.");
                    }
                } catch (NumberFormatException e) {
                    throw AiException.badRequest(def.label() + " must be a whole number.");
                }
            }
            case SWITCH -> {
                if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                    throw AiException.badRequest(def.label() + " must be true or false.");
                }
                return value.toLowerCase(Locale.ROOT);
            }
            case CHOICE -> {
                for (String c : def.choices()) {
                    if (c.equalsIgnoreCase(value)) {
                        return c;
                    }
                }
                throw AiException.badRequest(def.label() + " must be one of " + String.join(", ", def.choices()) + ".");
            }
            case URL -> {
                try {
                    URI u = URI.create(value);
                    if (u.getHost() == null || !("http".equals(u.getScheme()) || "https".equals(u.getScheme()))) {
                        throw new IllegalArgumentException();
                    }
                } catch (IllegalArgumentException e) {
                    throw AiException.badRequest(def.label() + " must be an address starting with http:// or https://.");
                }
                return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
            }
            case SECRET -> {
                if (value.length() < 8 || value.chars().anyMatch(Character::isWhitespace)) {
                    throw AiException.badRequest("That does not look like an API key.");
                }
            }
            default -> {
                if (value.length() > 6000) {
                    throw AiException.badRequest(def.label() + " is too long.");
                }
                if (def.key().equals(SettingsCatalog.TEMPERATURE) && !value.isEmpty()) {
                    try {
                        double t = Double.parseDouble(value);
                        if (t < 0 || t > 2) {
                            throw AiException.badRequest("Temperature is between 0 and 2.");
                        }
                    } catch (NumberFormatException e) {
                        throw AiException.badRequest("Temperature must be a number such as 0.2.");
                    }
                }
            }
        }
        return value;
    }
}
