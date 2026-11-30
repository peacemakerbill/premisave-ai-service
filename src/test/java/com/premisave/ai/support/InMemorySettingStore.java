package com.premisave.ai.support;

import com.premisave.ai.settings.SettingStore;
import com.premisave.ai.settings.StoredSetting;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InMemorySettingStore implements SettingStore {

    public final Map<String, StoredSetting> rows = new LinkedHashMap<>();

    @Override
    public List<StoredSetting> all() {
        return List.copyOf(rows.values());
    }

    @Override
    public void save(StoredSetting s) {
        rows.put(s.key, s);
    }

    @Override
    public void delete(String key) {
        rows.remove(key);
    }
}
