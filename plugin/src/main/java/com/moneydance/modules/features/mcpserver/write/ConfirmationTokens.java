package com.moneydance.modules.features.mcpserver.write;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Single-use tokens that tie a destructive write to the preview it came from.
 *
 * A dry run mints a token against a fingerprint of the change it just described.
 * The real call has to hand that token back, and the change is re-planned and
 * re-fingerprinted before it is applied — so a token authorises one specific
 * change, once, and stops authorising it if the book moved underneath.
 */
public final class ConfirmationTokens {

    /** How long a preview stays good for. */
    public static final long TTL_MILLIS = 10 * 60 * 1000L;

    private final Map<String, Entry> issued = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();

    public ConfirmationTokens(LongSupplier clock) {
        this.clock = clock;
    }

    public ConfirmationTokens() {
        this(System::currentTimeMillis);
    }

    /**
     * Issues a token for a described change.
     *
     * @param toolName the tool that previewed the change
     * @param planDescription the previewed change itself, rendered deterministically
     */
    public String mint(String toolName, String planDescription) {
        purgeExpired();
        String token = randomToken();
        issued.put(token, new Entry(fingerprint(toolName, planDescription), clock.getAsLong() + TTL_MILLIS));
        return token;
    }

    /**
     * Checks a token without using it up. Returns false if it is unknown, expired,
     * already used, or was issued for a different change.
     */
    public boolean verify(String token, String toolName, String planDescription) {
        purgeExpired();
        if (token == null || token.isEmpty()) return false;

        Entry entry = issued.get(token);
        if (entry == null) return false;
        if (entry.expiresAt <= clock.getAsLong()) return false;

        return entry.fingerprint.equals(fingerprint(toolName, planDescription));
    }

    /**
     * Checks and burns a token. Returns false if it is unknown, expired, already
     * used, or was issued for a different change.
     */
    public boolean consume(String token, String toolName, String planDescription) {
        boolean valid = verify(token, toolName, planDescription);
        if (token != null) issued.remove(token);
        return valid;
    }

    private void purgeExpired() {
        long now = clock.getAsLong();
        for (Iterator<Map.Entry<String, Entry>> it = issued.entrySet().iterator(); it.hasNext(); ) {
            if (it.next().getValue().expiresAt <= now) it.remove();
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return "mdc_" + hex(bytes);
    }

    private static String fingerprint(String toolName, String planDescription) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(String.valueOf(toolName).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
            digest.update(String.valueOf(planDescription).getBytes(StandardCharsets.UTF_8));
            return hex(digest.digest());
        } catch (Exception e) {
            // Cannot happen for SHA-256, but a token that never matches is the safe failure.
            return "unavailable:" + System.nanoTime();
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        return sb.toString();
    }

    private static final class Entry {
        final String fingerprint;
        final long expiresAt;

        Entry(String fingerprint, long expiresAt) {
            this.fingerprint = fingerprint;
            this.expiresAt = expiresAt;
        }
    }
}
