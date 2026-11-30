package com.premisave.ai.security;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenVerifierTest {

    static final String PREMISAVE_SECRET = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef-extra".getBytes(StandardCharsets.UTF_8));
    static final String DEVELOPER_SECRET = "developer-secret-for-tests-0123456789";
    static final Clock NOW = Clock.fixed(Instant.parse("2026-10-10T10:00:00Z"), ZoneOffset.UTC);

    private final TokenVerifier verifier = new TokenVerifier(PREMISAVE_SECRET, DEVELOPER_SECRET, "premisave-developer", List.of("ADMIN"), NOW);

    static String token(byte[] key, String payloadJson, String alg) throws Exception {
        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        String head = url.encodeToString(("{\"alg\":\"" + alg + "\",\"typ\":\"JWT\"}").getBytes(StandardCharsets.UTF_8));
        String body = url.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        String sig = url.encodeToString(mac.doFinal((head + "." + body).getBytes(StandardCharsets.US_ASCII)));
        return head + "." + body + "." + sig;
    }

    static byte[] premisaveKey() {
        return Arrays.copyOf(Base64.getDecoder().decode(PREMISAVE_SECRET), 32);
    }

    long later() {
        return NOW.instant().getEpochSecond() + 3600;
    }

    @Test
    void acceptsAnAuthServiceToken() throws Exception {
        String t = token(premisaveKey(), "{\"userId\":\"u1\",\"email\":\"a@b.c\",\"roles\":[\"ADMIN\"],\"exp\":" + later() + "}", "HS256");
        Principal p = verifier.verify("Bearer " + t);
        assertNotNull(p);
        assertEquals(Principal.Kind.PREMISAVE, p.kind());
        assertEquals("u1", p.userId());
        assertEquals("a@b.c", p.email());
        assertEquals("ADMIN", p.role());
        assertTrue(p.isAdmin(verifier.adminRoles()));
        assertEquals(t, p.tokenFor("wallet"));
        assertNull(p.tokenFor("developer"));
    }

    @Test
    void roleWithPrefixAndSingleValueAreUnderstood() throws Exception {
        String t = token(premisaveKey(), "{\"sub\":\"a@b.c\",\"userId\":\"u2\",\"role\":\"ROLE_admin\",\"exp\":" + later() + "}", "HS256");
        Principal p = verifier.verify(t);
        assertEquals("ADMIN", p.role());
        assertEquals("a@b.c", p.email());
    }

    @Test
    void refusesExpiredForgedAndWrongAlgorithm() throws Exception {
        String expired = token(premisaveKey(), "{\"userId\":\"u1\",\"exp\":" + (NOW.instant().getEpochSecond() - 5) + "}", "HS256");
        assertNull(verifier.verify(expired));
        String forged = token("another-key-another-key-another-ke".getBytes(StandardCharsets.UTF_8), "{\"userId\":\"u1\",\"exp\":" + later() + "}", "HS256");
        assertNull(verifier.verify(forged));
        String none = token(premisaveKey(), "{\"userId\":\"u1\",\"exp\":" + later() + "}", "none");
        assertNull(verifier.verify(none));
        String noExp = token(premisaveKey(), "{\"userId\":\"u1\"}", "HS256");
        assertNull(verifier.verify(noExp));
        assertNull(verifier.verify(null));
        assertNull(verifier.verify(""));
        assertNull(verifier.verify("Bearer not.a.token"));
    }

    @Test
    void refusesARefreshToken() throws Exception {
        String t = token(premisaveKey(), "{\"userId\":\"u1\",\"tokenType\":\"REFRESH\",\"exp\":" + later() + "}", "HS256");
        assertNull(verifier.verify(t));
    }

    @Test
    void acceptsADeveloperTokenFromTheRightIssuerOnly() throws Exception {
        byte[] key = DEVELOPER_SECRET.getBytes(StandardCharsets.UTF_8);
        String good = token(key, "{\"sub\":\"dev-1\",\"iss\":\"premisave-developer\",\"exp\":" + later() + "}", "HS256");
        Principal p = verifier.verify(good);
        assertNotNull(p);
        assertEquals(Principal.Kind.DEVELOPER, p.kind());
        assertEquals("dev:dev-1", p.owner());
        assertEquals(good, p.tokenFor("developer"));
        assertNull(p.tokenFor("wallet"));
        assertFalse(p.isAdmin(verifier.adminRoles()));
        String otherIssuer = token(key, "{\"sub\":\"dev-1\",\"iss\":\"someone-else\",\"exp\":" + later() + "}", "HS256");
        assertNull(verifier.verify(otherIssuer));
    }

    @Test
    void aDeveloperTokenCanRideAlongWithAnAccount() throws Exception {
        String t = token(premisaveKey(), "{\"userId\":\"u1\",\"exp\":" + later() + "}", "HS256");
        Principal p = verifier.verify(t).withDeveloperToken(" dev-token ");
        assertEquals("dev-token", p.tokenFor("developer"));
        assertTrue(p.reaches("developer"));
        assertEquals("u1", p.owner());
    }

    @Test
    void withoutASecretNothingVerifies() throws Exception {
        TokenVerifier none = new TokenVerifier("", "", "premisave-developer", List.of("ADMIN"), NOW);
        assertFalse(none.configured());
        String t = token(premisaveKey(), "{\"userId\":\"u1\",\"exp\":" + later() + "}", "HS256");
        assertNull(none.verify(t));
    }
}
