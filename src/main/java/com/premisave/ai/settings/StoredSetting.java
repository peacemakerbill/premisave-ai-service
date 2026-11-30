package com.premisave.ai.settings;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** A value an administrator saved from the app. Secrets are stored encrypted (see SecretBox). */
@Document("ai_settings")
public class StoredSetting {

    @Id
    public String key;
    public String value;
    public boolean secret;
    public String updatedBy;
    public Instant updatedAt;

    public StoredSetting() {
    }

    public StoredSetting(String key, String value, boolean secret, String updatedBy, Instant updatedAt) {
        this.key = key;
        this.value = value;
        this.secret = secret;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
    }
}
