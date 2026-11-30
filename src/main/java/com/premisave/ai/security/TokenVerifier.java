package com.premisave.ai.security;

import com.premisave.ai.util.Js;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Checks the two kinds of sign in token the agent accepts.
 *
 * A Premisave token is HS256, signed with the JWT_SECRET the auth, wallet, listing, property and messenger services share. The
 * key is derived the way those services derive it (Base64 text cut or padded to 32 bytes, or the raw text when it is not
 * Base64), so a token from the auth service verifies here. A developer token is HS256 signed with DEVELOPER_JWT_SECRET and
 * issued by the developer service. Refresh tokens are refused: only an access token proves a sign in.
 */
@Component
public class TokenVerifier {

    private final byte[] premisaveKey;
    private final byte[] developerKey;
    private final String developerIssuer;
    private final Set<String> adminRoles;
    private final Clock clock;

    @Autowired
    TokenVerifier(@Value("${ai.jwt.secret:}") String premisaveSecret,
                  @Value("${ai.developer-jwt.secret:}") String developerSecret,
                  @Value("${ai.developer-jwt.issuer:premisave-developer}") String developerIssuer,
                  @Value("${ai.admin-roles:ADMIN}") List<String> adminRoles) {
        this(premisaveSecret, developerSecret, developerIssuer, adminRoles, Clock.systemUTC());
    }

    public TokenVerifier(String premisaveSecret, String developerSecret, String developerIssuer, List<String> adminRoles, Clock clock) {
        this.premisaveKey = deriveKey(premisaveSecret == null ? "" : premisaveSecret.trim());
        this.developerKey = developerSecret == null || developerSecret.isBlank() ? new byte[0] : developerSecret.getBytes(StandardCharsets.UTF_8);
        this.developerIssuer = developerIssuer;
        this.adminRoles = adminRoles.stream().map(r -> r.trim().toUpperCase(Locale.ROOT)).filter(r -> !r.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.clock = clock;
    }

    public Set<String> adminRoles() {
        return adminRoles;
    }

    public boolean configured() {
        return premisaveKey.length > 0 || developerKey.length > 0;
    }

    /** The person behind a bearer token, or null when it is missing, forged or expired. */
    public Principal verify(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            return null;
        }
        String token = bearerToken.trim();
        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            token = token.substring(7).trim();
        }
        JsonNode premisave = claims(token, premisaveKey);
        if (premisave != null) {
            String type = Js.str(premisave, "tokenType");
            if ("REFRESH".equalsIgnoreCase(type)) {
                return null;
            }
            String userId = Js.str(premisave, "userId");
            String email = Js.str(premisave, "email");
            if (userId.isEmpty()) {
                userId = Js.str(premisave, "sub");
            }
            if (userId.isEmpty()) {
                return null;
            }
            if (email.isEmpty() && Js.str(premisave, "sub").contains("@")) {
                email = Js.str(premisave, "sub");
            }
            return new Principal(Principal.Kind.PREMISAVE, userId, email, role(premisave), token, null);
        }
        JsonNode developer = claims(token, developerKey);
        if (developer != null && developerIssuer.equals(Js.str(developer, "iss")) && !Js.str(developer, "sub").isEmpty()) {
            return new Principal(Principal.Kind.DEVELOPER, Js.str(developer, "sub"), "", "DEVELOPER", token, null);
        }
        return null;
    }

    private String role(JsonNode claims) {
        JsonNode r = claims.path("roles");
        if (r.isMissingNode() || r.isNull()) {
            r = claims.path("role");
        }
        String value = r.isArray() ? (r.size() > 0 ? Js.str(r.get(0)) : "") : Js.str(r);
        value = value.trim().toUpperCase(Locale.ROOT);
        if (value.startsWith("ROLE_")) {
            value = value.substring(5);
        }
        return value.isEmpty() ? "CLIENT" : value;
    }

    /** The claims when the signature is right, the algorithm is HS256 and the token has not expired. */
    private JsonNode claims(String token, byte[] key) {
        if (key.length == 0) {
            return null;
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            Base64.Decoder url = Base64.getUrlDecoder();
            JsonNode header = Js.parse(new String(url.decode(parts[0]), StandardCharsets.UTF_8));
            if (!"HS256".equals(Js.str(header, "alg"))) {
                return null;
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] expected = mac.doFinal((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!MessageDigest.isEqual(expected, url.decode(parts[2]))) {
                return null;
            }
            JsonNode claims = Js.parse(new String(url.decode(parts[1]), StandardCharsets.UTF_8));
            JsonNode exp = claims.path("exp");
            if (!exp.isNumber() || exp.asLong() * 1000L <= clock.millis()) {
                return null;
            }
            return claims;
        } catch (Exception e) {
            return null;
        }
    }

    /** The auth service's own derivation. */
    static byte[] deriveKey(String secret) {
        if (secret.isEmpty()) {
            return new byte[0];
        }
        try {
            return Arrays.copyOf(Base64.getDecoder().decode(secret), 32);
        } catch (IllegalArgumentException notBase64) {
            return secret.getBytes(StandardCharsets.UTF_8);
        }
    }
}
