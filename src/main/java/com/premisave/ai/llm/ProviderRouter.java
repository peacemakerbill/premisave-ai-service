package com.premisave.ai.llm;

import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.util.Text;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Picks the provider for each model call from the settings, so an administrator can switch between Claude, DeepSeek and
 * OpenAI without a restart. With the fallback switch on, a provider that cannot answer (bad key, busy, down) is followed by the
 * others that have a key.
 */
@Component
public class ProviderRouter {

    private static final Logger log = LoggerFactory.getLogger(ProviderRouter.class);

    /** The provider that answered, with what it said. */
    public record Routed(ProviderId provider, Llm.Response response) {
    }

    private final SettingsService settings;
    private final Map<ProviderId, LlmClient> clients = new EnumMap<>(ProviderId.class);

    public ProviderRouter(SettingsService settings, List<LlmClient> available) {
        this.settings = settings;
        for (LlmClient c : available) {
            clients.put(c.id(), c);
        }
    }

    public ProviderId active() {
        return ProviderId.parse(settings.get(SettingsCatalog.PROVIDER)).orElse(ProviderId.ANTHROPIC);
    }

    public Llm.Config config(ProviderId id) {
        String base = settings.get(id.settingKey("base-url"));
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return new Llm.Config(id, settings.get(id.settingKey("api-key")), settings.get(id.settingKey("model")), base,
                Math.max(256, settings.integer(SettingsCatalog.MAX_TOKENS, 4096)), settings.decimal(SettingsCatalog.TEMPERATURE));
    }

    public boolean configured(ProviderId id) {
        return !Text.blank(settings.get(id.settingKey("api-key")));
    }

    /** The providers to try, in order: the active one, then (with fallback on) the others that have a key. */
    public List<ProviderId> order() {
        List<ProviderId> out = new ArrayList<>();
        out.add(active());
        if ("true".equalsIgnoreCase(settings.get(SettingsCatalog.FALLBACK))) {
            for (ProviderId p : ProviderId.values()) {
                if (!out.contains(p) && configured(p)) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    public Routed complete(Llm.Request request) {
        return complete(request, null);
    }

    /**
     * Asks the providers in order. With a [sink] and the stream switch on, the words reach the sink as the model writes them. A
     * stream that fails is asked again whole on the same provider when that is likely to help (the provider refused the stream
     * request, or the stream broke after words had come). When another provider takes over, the sink is told to forget what it had.
     */
    public Routed complete(Llm.Request request, Llm.Sink sink) {
        Tracked tracked = sink != null && settings.flag(SettingsCatalog.STREAM) ? new Tracked(sink) : null;
        LlmException last = null;
        for (ProviderId id : order()) {
            if (!configured(id)) {
                if (last == null) {
                    last = new LlmException(LlmException.Kind.NO_KEY, id, 0,
                            id.label() + " has no API key. An administrator can add one under Settings, Premisave AI, or in .env.");
                }
                continue;
            }
            try {
                return new Routed(id, answer(id, request, tracked));
            } catch (LlmException e) {
                log.warn("{} failed: {}", id, e.getMessage());
                last = e;
                if (tracked != null) {
                    tracked.reset();
                }
                if (!e.worthTryingElsewhere()) {
                    break;
                }
            }
        }
        throw last != null ? last : new LlmException(LlmException.Kind.NO_KEY, active(), 0, "No AI provider has an API key yet.");
    }

    private Llm.Response answer(ProviderId id, Llm.Request request, Tracked tracked) {
        LlmClient client = client(id);
        Llm.Config config = config(id);
        if (tracked == null) {
            return client.complete(config, request);
        }
        try {
            return client.stream(config, request, tracked);
        } catch (LlmException e) {
            boolean refused = e.kind() == LlmException.Kind.BAD_REQUEST;
            boolean broke = e.kind() == LlmException.Kind.NETWORK && tracked.any;
            if (!refused && !broke) {
                throw e;
            }
            log.info("Streaming from {} failed ({}). Asking again without streaming.", id, e.getMessage());
            tracked.reset();
            return client.complete(config, request);
        }
    }

    /** Remembers whether any words have gone to the sink, so a reset is only passed on when there is something to forget. */
    private static final class Tracked implements Llm.Sink {

        private final Llm.Sink inner;
        boolean any;

        Tracked(Llm.Sink inner) {
            this.inner = inner;
        }

        @Override
        public void text(String delta) {
            any = true;
            inner.text(delta);
        }

        @Override
        public void reset() {
            if (any) {
                any = false;
                inner.reset();
            }
        }
    }

    public LlmClient client(ProviderId id) {
        LlmClient c = clients.get(id);
        if (c == null) {
            throw new IllegalStateException("No client for " + id);
        }
        return c;
    }
}
