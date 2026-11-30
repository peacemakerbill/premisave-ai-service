package com.premisave.ai.tools;

import com.premisave.ai.util.Js;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiRequestTest {

    private static ApiRequest parse(String json) {
        return ApiRequest.parse(Js.parse(json));
    }

    @Test
    void fillsPlaceholdersAndKeepsQuery() {
        ApiRequest r = parse("{\"service\":\"listing\",\"method\":\"get\",\"path\":\"/listings/{id}/photos\",\"path_params\":{\"id\":\"abc 1\"},\"query\":{\"page\":0,\"tags\":[\"a\",\"b\"]}}");
        assertNull(r.error());
        assertEquals("GET", r.method());
        assertEquals("/listings/abc%201/photos", r.path());
        assertEquals("0", r.query().get("page"));
        assertEquals("a,b", r.query().get("tags"));
    }

    @Test
    void movesAQueryStringIntoTheQuery() {
        ApiRequest r = parse("{\"service\":\"wallet\",\"method\":\"GET\",\"path\":\"/wallet/transactions?size=5&type=a%20b\"}");
        assertNull(r.error());
        assertEquals("/wallet/transactions", r.path());
        assertEquals("5", r.query().get("size"));
        assertEquals("a b", r.query().get("type"));
    }

    @Test
    void missingPlaceholderValueIsAnError() {
        assertNotNull(parse("{\"service\":\"listing\",\"method\":\"GET\",\"path\":\"/listings/{id}\"}").error());
    }

    @Test
    void unknownServiceIsAnError() {
        assertNotNull(parse("{\"service\":\"bank\",\"method\":\"GET\",\"path\":\"/x\"}").error());
    }

    @Test
    void nothingCanPointSomewhereElse() {
        String[] bad = {"http://evil.test/x", "//evil.test/x", "/a/../auth/signin", "/a\\\\b", "/a;x=1/b", "/%61uth/signin", "relative/path", "/a#frag"};
        for (String p : bad) {
            ApiRequest r = parse("{\"service\":\"wallet\",\"method\":\"GET\",\"path\":" + Js.write(p) + "}");
            assertNotNull(r.error(), p);
        }
    }

    @Test
    void aPathParamCannotClimbOrSlash() {
        for (String v : new String[] {"..", "../auth", "a/b"}) {
            ApiRequest r = parse("{\"service\":\"listing\",\"method\":\"GET\",\"path\":\"/listings/{id}\",\"path_params\":{\"id\":" + Js.write(v) + "}}");
            assertNotNull(r.error(), v);
        }
    }

    @Test
    void describeShowsWhatWillBeSent() {
        ApiRequest r = parse("{\"service\":\"wallet\",\"method\":\"POST\",\"path\":\"/wallet/transfer\",\"body\":{\"amount\":500,\"toUserId\":\"u2\"}}");
        String d = r.describe();
        assertTrue(d.startsWith("POST wallet/wallet/transfer"), d);
        assertTrue(d.contains("500") && d.contains("u2"), d);
    }
}
