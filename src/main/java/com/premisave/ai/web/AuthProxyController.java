package com.premisave.ai.web;

import com.premisave.ai.security.RateLimiter;
import com.premisave.ai.tools.ServiceGateway;
import com.premisave.ai.util.ApiResponse;
import com.premisave.ai.util.Js;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Lets the console sign in without pasting a token: it passes the email and password to the auth service (or the developer
 * service) and hands the answer back untouched. Nothing is stored here. Each address may try ten times a minute.
 */
@RestController
@RequestMapping("/api/ai/auth")
public class AuthProxyController {

    private final ServiceGateway gateway;
    private final RateLimiter limiter;

    public AuthProxyController(ServiceGateway gateway, RateLimiter limiter) {
        this.gateway = gateway;
        this.limiter = limiter;
    }

    @PostMapping("/signin")
    public ResponseEntity<String> signin(HttpServletRequest request, @RequestBody JsonNode body) {
        return forward(request, "auth", "/auth/signin", body);
    }

    @PostMapping("/developer-signin")
    public ResponseEntity<String> developerSignin(HttpServletRequest request, @RequestBody JsonNode body) {
        return forward(request, "developer", "/api/v1/auth/login", body);
    }

    private ResponseEntity<String> forward(HttpServletRequest request, String service, String path, JsonNode body) {
        if (!limiter.allow("signin:" + request.getRemoteAddr(), 10)) {
            return json(429, Js.write(ApiResponse.fail("Too many sign in attempts. Wait a minute.")));
        }
        if (!Js.isObject(body)) {
            return json(400, Js.write(ApiResponse.fail("Send the email and password as JSON.")));
        }
        try {
            ServiceGateway.Reply r = gateway.anonymous(service, "POST", path, body, Map.of("X-Client-Platform", "console"));
            return json(r.status(), r.body());
        } catch (ServiceGateway.GatewayException e) {
            return json(502, Js.write(ApiResponse.fail(e.getMessage())));
        }
    }

    private static ResponseEntity<String> json(int status, String body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
