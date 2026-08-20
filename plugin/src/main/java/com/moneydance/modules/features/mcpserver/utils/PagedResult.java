package com.moneydance.modules.features.mcpserver.utils;

import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;

/**
 * The envelope returned by tools that page their results.
 *
 * Every response states how many rows matched in total and whether more remain,
 * so a caller is never handed a silently shortened list.
 */
public class PagedResult {

    public static JsonObjectBuilder of(String itemsKey, JsonArrayBuilder items, int totalCount, PageWindow page) {
        boolean hasMore = page.hasMore(totalCount);
        return new JsonObjectBuilder()
            .putArray(itemsKey, items)
            .put("total_count", totalCount)
            .put("returned", items.size())
            .put("offset", page.offset)
            .put("limit", page.limit)
            .put("has_more", hasMore)
            .put("truncated", hasMore);
    }
}
