package com.premisave.ai.security;

import com.premisave.ai.util.ApiResponse;
import com.premisave.ai.util.Js;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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

    public AuthInterceptor(TokenVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String header = request.getHeader("Authorization");
        Principal principal = verifier.verify(header);
        if (principal == null) {
            reject(response, 401, verifier.configured()
                    ? "Sign in again: the token is missing, expired or not valid for this service."
                    : "This service has no JWT_SECRET, so it cannot check who you are.");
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
