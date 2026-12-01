package com.premisave.ai.prefs;

import com.premisave.ai.model.Preferences;

import java.util.Optional;

/** Where each person's AI settings are kept. The Mongo version is MongoPreferenceStore. */
public interface PreferenceStore {

    Optional<Preferences> find(String owner);

    Preferences save(Preferences preferences);

    void delete(String owner);
}
