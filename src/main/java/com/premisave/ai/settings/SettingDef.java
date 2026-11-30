package com.premisave.ai.settings;

import java.util.List;

/**
 * One setting an administrator can see and change. The key is the property name, for example ai.provider. [envName] is the
 * .env variable it normally comes from. A saved value wins over .env, and Reset deletes it so .env applies again.
 */
public record SettingDef(String key, String label, String group, Kind kind, String description, String envName, List<String> choices) {

    public enum Kind { TEXT, LONG_TEXT, URL, NUMBER, SWITCH, CHOICE, SECRET }

    public boolean secret() {
        return kind == Kind.SECRET;
    }

    static SettingDef text(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.TEXT, description, envName, List.of());
    }

    static SettingDef longText(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.LONG_TEXT, description, envName, List.of());
    }

    static SettingDef url(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.URL, description, envName, List.of());
    }

    static SettingDef number(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.NUMBER, description, envName, List.of());
    }

    static SettingDef flag(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.SWITCH, description, envName, List.of());
    }

    static SettingDef choice(String key, String label, String group, String description, String envName, List<String> choices) {
        return new SettingDef(key, label, group, Kind.CHOICE, description, envName, choices);
    }

    static SettingDef secret(String key, String label, String group, String description, String envName) {
        return new SettingDef(key, label, group, Kind.SECRET, description, envName, List.of());
    }
}
