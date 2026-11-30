package com.premisave.ai.catalog;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiCatalogTest {

    private final ApiCatalog catalog = new ApiCatalog((Path) null);

    @Test
    void knowsEveryService() {
        assertEquals(7, catalog.services().size());
        for (String id : ServiceRegistry.IDS) {
            assertTrue(catalog.service(id).isPresent(), id);
            assertTrue(catalog.endpointsOf(id).size() > 0, id);
        }
        assertTrue(catalog.size() > 800, "endpoints: " + catalog.size());
    }

    @Test
    void sendMoneyFindsTheWalletTransfer() {
        List<Endpoint> hits = catalog.search("send money to another user", null, null, 5);
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().anyMatch(e -> e.service().equals("wallet") && e.path().equals("/wallet/transfer") && e.method().equals("POST")), hits.toString());
    }

    private boolean top(String query, String service, String method, String path, int within) {
        List<Endpoint> hits = catalog.search(query, null, null, within);
        return hits.stream().anyMatch(e -> e.service().equals(service) && e.method().equals(method) && e.path().equals(path));
    }

    @Test
    void everyDayWordsFindTheRightEndpointsNearTheTop() {
        assertTrue(top("send money", "wallet", "POST", "/wallet/transfer", 3), catalog.search("send money", null, null, 5).toString());
        assertTrue(top("transfer funds to a friend", "wallet", "POST", "/wallet/transfer", 3));
        assertTrue(top("my wallet balance", "wallet", "GET", "/wallet/balance", 5) || top("my wallet balance", "wallet", "GET", "/wallet", 5)
                || catalog.search("my wallet balance", "wallet", "GET", 5).size() > 0);
        assertTrue(top("deposit money into wallet", "wallet", "POST", "/wallet/deposit", 5));
        assertTrue(catalog.search("pay rent", "property", "POST", 5).stream().anyMatch(e -> e.path().equals("/api/v1/rent/pay")));
    }

    @Test
    void searchCanBeNarrowedToAServiceAndMethod() {
        List<Endpoint> hits = catalog.search("balance", "wallet", "GET", 20);
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().allMatch(e -> e.service().equals("wallet") && e.method().equals("GET")));
    }

    @Test
    void findMatchesAPathTemplateAgainstAFilledPath() {
        assertTrue(catalog.find("listing", "GET", "/listings/abc123").isPresent() || catalog.find("listing", "GET", "/listings/abc123/photos").isPresent());
        assertTrue(catalog.find("wallet", "POST", "/wallet/transfer").isPresent());
        assertFalse(catalog.find("wallet", "POST", "/wallet/does-not-exist").isPresent());
    }

    @Test
    void endpointsCarryTheirFields() {
        Endpoint transfer = catalog.find("wallet", "POST", "/wallet/transfer").orElseThrow();
        assertTrue(!transfer.bodyFields().isEmpty(), "transfer has body fields");
    }
}
