package com.premisave.ai.security;

import java.util.Set;

/**
 * Who is talking to the agent. The agent acts as this person: every call it makes to another service carries this person's
 * own token, so each service decides what they may do, exactly as if they had used the app.
 *
 * A Premisave account (auth service token) reaches the auth, messenger, listing, wallet, property and C2B services. A
 * developer account reaches the developer service. [developerToken] lets a Premisave person bring a developer token along as
 * well, so one chat can use both. It is held for the length of a run and never saved.
 */
public record Principal(Kind kind, String userId, String email, String role, String token, String developerToken) {

    public enum Kind { PREMISAVE, DEVELOPER }

    public boolean isAdmin(Set<String> adminRoles) {
        return kind == Kind.PREMISAVE && role != null && adminRoles.contains(role);
    }

    public Principal withDeveloperToken(String value) {
        return new Principal(kind, userId, email, role, token, value == null || value.isBlank() ? null : value.trim());
    }

    /** The token to send to [service], or null when this person has none for it. */
    public String tokenFor(String service) {
        if ("developer".equals(service)) {
            if (kind == Kind.DEVELOPER) {
                return token;
            }
            return developerToken;
        }
        return kind == Kind.PREMISAVE ? token : null;
    }

    public boolean reaches(String service) {
        return tokenFor(service) != null;
    }

    /** The key that owns this person's conversations, reports and files. A developer id can never collide with an account id. */
    public String owner() {
        return kind == Kind.DEVELOPER ? "dev:" + userId : userId;
    }

    public String label() {
        if (email != null && !email.isBlank()) {
            return email;
        }
        return userId;
    }
}
