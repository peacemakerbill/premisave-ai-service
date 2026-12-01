package com.premisave.ai.security;

import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedactorTest {

    @Test
    void fieldsThatHoldSecretsAreHiddenAndOrdinaryOnesAreNot() {
        String in = "{\"name\":\"Jane\",\"password\":\"hunter2\",\"accessToken\":\"abc\",\"refresh_token\":\"def\",\"apiKey\":\"k-1\",\"clientSecret\":\"s\","
                + "\"pin\":1234,\"otp\":\"998877\",\"passwordHash\":\"$2a$10$abcdefghijklmnopqrstuuabcdefghijklmnopqrstuvwxyz0123456\",\"cardNumber\":\"4111111111111111\","
                + "\"tokenType\":\"Bearer\",\"hasPassword\":true,\"apiKeyId\":\"id-7\",\"expiresIn\":3600,\"tokenCount\":2,\"balance\":1200}";
        String out = Redactor.jsonText(in);
        for (String secret : new String[] {"hunter2", "\"abc\"", "\"def\"", "k-1", "\"s\"", "1234", "998877", "$2a$", "4111111111111111"}) {
            assertFalse(out.contains(secret), secret + " in " + out);
        }
        for (String keep : new String[] {"Jane", "\"tokenType\":\"Bearer\"", "\"hasPassword\":true", "id-7", "3600", "\"tokenCount\":2", "1200"}) {
            assertTrue(out.contains(keep), keep + " missing in " + out);
        }
    }

    @Test
    void secretsInsideTextAreFoundByTheirShape() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dBjftJeZ4CVPmB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String text = "Use Bearer abcdefghijklmnopqrstuvwxyz123456 or " + jwt + " with sk-ant-api03-abcdefghijklmnopqrstuvwx and github_pat_11AAAAAAA0abcdefghijklmnop "
                + "and mongodb://admin:SuperSecret9@db.internal:27017/x and AKIAABCDEFGHIJKLMNOP. Card 4111 1111 1111 1111 expires soon. Order 1700000000000 is shipped.";
        String out = Redactor.text(text);
        for (String secret : new String[] {"abcdefghijklmnopqrstuvwxyz123456", jwt, "sk-ant-api03", "github_pat_11", "SuperSecret9", "AKIAABCDEFGHIJKLMNOP", "4111 1111 1111"}) {
            assertFalse(out.contains(secret), secret + " in " + out);
        }
        assertTrue(out.contains("**** 1111"), out);
        assertTrue(out.contains("1700000000000") && out.contains("expires soon"), out);
    }

    @Test
    void aPrivateKeyBlockIsRemoved() {
        String out = Redactor.text("key:\n-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQEFAASC\n-----END PRIVATE KEY-----\nthanks");
        assertFalse(out.contains("MIIEvQ"), out);
        assertTrue(out.contains("thanks"), out);
    }

    @Test
    void assignedSecretsInPlainTextAreHiddenButProseIsNot() {
        String out = Redactor.text("DB_PASSWORD=Pa55w0rd-long and api_key: \"abc123\" while the token: expires soon and password: required");
        assertFalse(out.contains("Pa55w0rd-long") || out.contains("abc123"), out);
        assertTrue(out.contains("expires soon") && out.contains("password: required"), out);
    }

    @Test
    void jsonThatIsCutOffIsStillCleaned() {
        String out = Redactor.jsonText("{\"items\":[{\"id\":1,\"password\":\"hunter22\",\"note\":\"the rest was cut");
        assertFalse(out.contains("hunter22"), out);
    }

    @Test
    void nestedStringsAreCleanedToo() {
        String out = Js.write(Redactor.json(Js.parse("{\"log\":{\"line\":\"called with Bearer abcdefghijklmnopqrstuvwxyz0123\"}}")));
        assertFalse(out.contains("abcdefghijklmnopqrstuvwxyz0123"), out);
        assertEquals("[hidden]", Redactor.MASK);
    }
}
