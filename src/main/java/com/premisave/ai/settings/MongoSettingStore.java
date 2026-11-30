package com.premisave.ai.settings;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Saved settings in MongoDB, one document per key. */
@Repository
public class MongoSettingStore implements SettingStore {

    private final MongoTemplate mongo;

    public MongoSettingStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public List<StoredSetting> all() {
        return mongo.findAll(StoredSetting.class);
    }

    @Override
    public void save(StoredSetting setting) {
        mongo.save(setting);
    }

    @Override
    public void delete(String key) {
        mongo.remove(Query.query(Criteria.where("_id").is(key)), StoredSetting.class);
    }
}
