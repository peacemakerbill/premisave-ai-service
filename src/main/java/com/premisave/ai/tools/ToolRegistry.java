package com.premisave.ai.tools;

import com.premisave.ai.llm.Llm;
import com.premisave.ai.settings.SettingsService;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** All the tools, and the ones an administrator has switched on. */
@Component
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final SettingsService settings;

    public ToolRegistry(List<Tool> all, SettingsService settings) {
        this.settings = settings;
        for (Tool t : all) {
            tools.put(t.name(), t);
        }
    }

    /** The tool called [name] if it exists and is switched on. */
    public Optional<Tool> find(String name) {
        Tool t = tools.get(name);
        return t != null && t.enabled(settings) ? Optional.of(t) : Optional.empty();
    }

    public List<Tool> enabled() {
        return tools.values().stream().filter(t -> t.enabled(settings)).toList();
    }

    /** The tools in the shape the model providers take. */
    public List<Llm.Tool> forModel() {
        return enabled().stream().map(t -> new Llm.Tool(t.name(), t.description(), t.schema())).toList();
    }
}
