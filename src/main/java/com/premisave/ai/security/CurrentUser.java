package com.premisave.ai.security;

import jakarta.servlet.http.HttpServletRequest;

/** Reads the person the sign in check put on the request. */
public final class CurrentUser {

    public static final String ATTRIBUTE = "premisave.ai.principal";

    private CurrentUser() {
    }

    public static Principal of(HttpServletRequest request) {
        Object p = request.getAttribute(ATTRIBUTE);
        if (p instanceof Principal principal) {
            return principal;
        }
        throw new com.premisave.ai.util.AiException(401, "UNAUTHORIZED", "Sign in first.");
    }
}
