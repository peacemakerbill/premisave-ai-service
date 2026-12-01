package com.premisave.ai.security;

import com.premisave.ai.util.ApiResponse;
import com.premisave.ai.util.Js;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * The sign in check for the agent's API. A good token puts the person on the request. The administrator paths also need the
 * administrator role of a Premisave account. A request with a preflight method passes, so browsers can ask first.
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final TokenVerifier verifier;
    private final RateLimiter limiter;
    private final int failedPerMinute;
    private final int requestsPerMinute;

    public AuthInterceptor(TokenVerifier verifier, RateLimiter limiter, @Value("${ai.security.failed-auth-per-minute:30}") int failedPerMinute,
                           @Value("${ai.security.requests-per-minute:300}") int requestsPerMinute) {
        this.verifier = verifier;
        this.limiter = limiter;
        this.failedPerMinute = failedPerMinute;
        this.requestsPerMinute = requestsPerMinute;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String header = request.getHeader("Authorization");
        Principal principal = verifier.verify(header);
        if (principal == null) {
            // Someone guessing tokens is slowed down: each address may fail only so many times a minute.
            if (!limiter.allow("badauth:" + request.getRemoteAddr(), failedPerMinute)) {
                reject(response, 429, "Too many failed attempts. Wait a minute.");
                return false;
            }
            reject(response, 401, "Sign in again: the token is missing, expired or not valid for this service.");
            return false;
        }
        String developerToken = request.getHeader("X-Developer-Token");
        if (developerToken != null && !developerToken.isBlank() && principal.kind() == Principal.Kind.PREMISAVE) {
            principal = principal.withDeveloperToken(developerToken);
        }
        if (request.getRequestURI().startsWith("/admin/") && !principal.isAdmin(verifier.adminRoles())) {
            reject(response, 403, "Only a Premisave administrator can do this.");
            return false;
        }
        if (!limiter.allow("requests:" + principal.owner(), requestsPerMinute)) {
            reject(response, 429, "Too many requests. Wait a moment and try again.");
            return false;
        }
        request.setAttribute(CurrentUser.ATTRIBUTE, principal);
        return true;
    }

    private static void reject(HttpServletResponse response, int status, String message) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getOutputStream().write(Js.write(ApiResponse.fail(message)).getBytes(StandardCharsets.UTF_8));
    }
}
