package com.premisave.ai.support;

import com.premisave.ai.model.Preferences;
import com.premisave.ai.prefs.PreferenceStore;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public class InMemoryPreferenceStore implements PreferenceStore {

    public final Map<String, Preferences> rows = new LinkedHashMap<>();

    @Override
    public Optional<Preferences> find(String owner) {
        return Optional.ofNullable(rows.get(owner));
    }

    @Override
    public Preferences save(Preferences p) {
        rows.put(p.id, p);
        return p;
    }

    @Override
    public void delete(String owner) {
        rows.remove(owner);
    }
}
