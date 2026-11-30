package com.premisave.ai.catalog;

/** A Premisave service: what it does, which sign in it takes ("premisave" or "developer") and how many endpoints the catalogue knows. */
public record ServiceInfo(String id, String summary, String auth, int endpoints) {
}
