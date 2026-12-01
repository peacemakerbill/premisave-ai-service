package com.premisave.ai.prefs;

import com.premisave.ai.model.Preferences;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** Each person's AI settings in MongoDB, one document per person. */
@Repository
public class MongoPreferenceStore implements PreferenceStore {

    private final MongoTemplate mongo;

    public MongoPreferenceStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<Preferences> find(String owner) {
        return Optional.ofNullable(mongo.findById(owner, Preferences.class));
    }

    @Override
    public Preferences save(Preferences preferences) {
        return mongo.save(preferences);
    }

    @Override
    public void delete(String owner) {
        mongo.remove(Query.query(Criteria.where("_id").is(owner)), Preferences.class);
    }
}
