package com.moneydance.modules.features.mcpserver.utils;

import com.moneydance.modules.features.mcpserver.json.JsonParser;

/**
 * A limit/offset window over a result set.
 *
 * Tools that can return unbounded numbers of rows use this so that callers are
 * told what they received rather than silently handed a truncated list.
 */
public final class PageWindow {

    public final int limit;
    public final int offset;

    private PageWindow(int limit, int offset) {
        this.limit = limit;
        this.offset = offset;
    }

    /**
     * Reads "limit" and "offset" from a tool's parameters.
     * Missing, unparseable or non-positive limits fall back to the default;
     * limits above the maximum are capped; negative offsets are clamped to zero.
     */
    public static PageWindow fromParams(String paramsJson, int defaultLimit, int maxLimit) {
        int limit = readInt(paramsJson, "limit", defaultLimit);
        if (limit <= 0) limit = defaultLimit;
        if (limit > maxLimit) limit = maxLimit;

        int offset = readInt(paramsJson, "offset", 0);
        if (offset < 0) offset = 0;

        return new PageWindow(limit, offset);
    }

    /** True if the row at this zero-based index falls inside the window. */
    public boolean includes(int index) {
        return index >= offset && index < offset + limit;
    }

    /** True once the index has moved past the window, so iteration can stop collecting. */
    public boolean isPastWindow(int index) {
        return index >= offset + limit;
    }

    /** True if rows exist beyond this window in a result set of the given size. */
    public boolean hasMore(int totalCount) {
        return totalCount > offset + limit;
    }

    private static int readInt(String paramsJson, String key, int fallback) {
        String raw = JsonParser.getString(paramsJson, key);
        if (raw == null) return fallback;
        try {
            return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Long.parseLong(raw.trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
