package com.premisave.ai.settings;

import java.util.List;

/** Where saved settings live. The Mongo version is MongoSettingStore. */
public interface SettingStore {

    List<StoredSetting> all();

    void save(StoredSetting setting);

    void delete(String key);
}
