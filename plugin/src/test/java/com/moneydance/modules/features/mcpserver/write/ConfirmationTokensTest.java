package com.moneydance.modules.features.mcpserver.write;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ConfirmationTokensTest {

    private static class FakeClock {
        long now = 1_000_000L;
        long millis() { return now; }
    }

    @Test
    void testATokenConfirmsTheChangeItWasMintedFor() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        String token = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");

        assertTrue(tokens.consume(token, "delete_transaction", "{\"id\":\"abc\"}"));
    }

    @Test
    void testATokenIsRejectedForADifferentChange() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        String token = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");

        assertFalse(tokens.consume(token, "delete_transaction", "{\"id\":\"different\"}"),
            "a token must not authorise a change other than the one previewed");
    }

    @Test
    void testATokenIsRejectedForADifferentTool() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        String token = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");

        assertFalse(tokens.consume(token, "reconcile_account", "{\"id\":\"abc\"}"));
    }

    @Test
    void testATokenCanOnlyBeUsedOnce() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        String token = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");

        assertTrue(tokens.consume(token, "delete_transaction", "{\"id\":\"abc\"}"));
        assertFalse(tokens.consume(token, "delete_transaction", "{\"id\":\"abc\"}"),
            "a replayed token must not apply the change twice");
    }

    @Test
    void testATokenExpires() {
        FakeClock clock = new FakeClock();
        ConfirmationTokens tokens = new ConfirmationTokens(clock::millis);
        String token = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");

        clock.now += ConfirmationTokens.TTL_MILLIS + 1;
        assertFalse(tokens.consume(token, "delete_transaction", "{\"id\":\"abc\"}"));
    }

    @Test
    void testUnknownTokensAreRejected() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        assertFalse(tokens.consume("not-a-token", "delete_transaction", "{}"));
        assertFalse(tokens.consume(null, "delete_transaction", "{}"));
        assertFalse(tokens.consume("", "delete_transaction", "{}"));
    }

    @Test
    void testTokensAreDistinct() {
        ConfirmationTokens tokens = new ConfirmationTokens(() -> 0L);
        String first = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");
        String second = tokens.mint("delete_transaction", "{\"id\":\"abc\"}");
        assertNotEquals(first, second);
    }
}
