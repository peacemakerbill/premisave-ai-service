package com.premisave.ai.tools;

import com.premisave.ai.support.Fixture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolPolicyTest {

    private final Fixture f = new Fixture();
    private final ToolPolicy policy = f.policy;

    @Test
    void readsAreReads() {
        assertEquals(Risk.READ, policy.classify("GET", "/wallet/balance"));
        assertEquals(Risk.READ, policy.classify("get", "/listings?size=5"));
    }

    @Test
    void questionsPostedAreReads() {
        assertEquals(Risk.READ, policy.classify("POST", "/wallet/statement"));
        assertEquals(Risk.READ, policy.classify("POST", "/admin/users/search"));
    }

    @Test
    void moneyMovesAreMoney() {
        assertEquals(Risk.MONEY, policy.classify("POST", "/wallet/transfer"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/wallet/deposit"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/api/v1/rent/pay"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/disbursements/b2pochi"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/admin/wallet/wallets/abc/credit"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/admin/reconciliation/deposits/abc/approve"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/admin/bookings/abc/resolve-payment"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/admin/bookings/abc/retry-payout"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/bookings"));
        assertEquals(Risk.MONEY, policy.classify("POST", "/bookings/abc/cancel"));
    }

    @Test
    void ordinaryChangesAreWrites() {
        assertEquals(Risk.WRITE, policy.classify("POST", "/api/messages"));
        assertEquals(Risk.WRITE, policy.classify("PUT", "/wallet/freeze"));
        assertEquals(Risk.WRITE, policy.classify("PATCH", "/listings/abc"));
        assertEquals(Risk.WRITE, policy.classify("POST", "/bookings/abc/review"));
    }

    @Test
    void deletesAreDeletes() {
        assertEquals(Risk.DELETE, policy.classify("DELETE", "/listings/abc"));
    }

    @Test
    void blockedPathsAreRefusedInAnyDress() {
        assertNotNull(policy.blockedReason("POST", "/auth/signin", Risk.WRITE));
        assertNotNull(policy.blockedReason("POST", "/AUTH/SIGNIN", Risk.WRITE));
        assertNotNull(policy.blockedReason("POST", "/auth/signin/", Risk.WRITE));
        assertNotNull(policy.blockedReason("GET", "/internal/users/42", Risk.READ));
        assertNotNull(policy.blockedReason("PUT", "/api/admin/settings/mail", Risk.WRITE));
        assertNotNull(policy.blockedReason("PUT", "/admin/settings", Risk.WRITE));
        assertNotNull(policy.blockedReason("POST", "/payments/stripe/webhook", Risk.MONEY));
        assertNotNull(policy.blockedReason("GET", "/system/test-token", Risk.READ));
        assertNull(policy.blockedReason("GET", "/wallet/balance", Risk.READ));
        assertNull(policy.blockedReason("GET", "/listings/abc/settings-guide", Risk.READ));
    }

    @Test
    void unknownMethodsAreRefused() {
        assertNotNull(policy.blockedReason("TRACE", "/wallet/balance", Risk.READ));
        assertNotNull(policy.blockedReason("CONNECT", "/wallet/balance", Risk.READ));
    }

    @Test
    void moneySwitchedOffRefusesMoney() {
        assertNull(policy.blockedReason("POST", "/wallet/transfer", Risk.MONEY));
        f.with("ai.allow-money", "false");
        assertNotNull(policy.blockedReason("POST", "/wallet/transfer", Risk.MONEY));
        assertNull(policy.blockedReason("POST", "/api/messages", Risk.WRITE));
    }

    @Test
    void moneyAndEmailAlwaysAsk() {
        for (String mode : new String[] {"WRITES", "SENSITIVE", "MONEY_ONLY"}) {
            f.with("ai.confirm-mode", mode);
            assertTrue(policy.needsApproval(Risk.MONEY), mode);
            assertTrue(policy.needsApproval(Risk.EMAIL), mode);
            assertFalse(policy.needsApproval(Risk.READ), mode);
            assertFalse(policy.needsApproval(Risk.SAFE), mode);
        }
    }

    @Test
    void askingForWritesAndDeletesFollowsTheMode() {
        f.with("ai.confirm-mode", "WRITES");
        assertTrue(policy.needsApproval(Risk.WRITE));
        assertTrue(policy.needsApproval(Risk.DELETE));
        f.with("ai.confirm-mode", "SENSITIVE");
        assertFalse(policy.needsApproval(Risk.WRITE));
        assertTrue(policy.needsApproval(Risk.DELETE));
        f.with("ai.confirm-mode", "MONEY_ONLY");
        assertFalse(policy.needsApproval(Risk.WRITE));
        assertFalse(policy.needsApproval(Risk.DELETE));
    }

    @Test
    void globsUnderstandStarsAndDoubleStars() {
        assertTrue(Globs.matches("/a/*/c", "/a/b/c"));
        assertFalse(Globs.matches("/a/*/c", "/a/b/x/c"));
        assertTrue(Globs.matches("/a/**", "/a/b/x/c"));
        assertTrue(Globs.matches("/**/webhook", "/webhook"));
        assertTrue(Globs.matches("/**/webhook", "/payments/stripe/webhook"));
        assertFalse(Globs.matches("/**/webhook", "/payments/stripe/webhooks"));
    }
}
