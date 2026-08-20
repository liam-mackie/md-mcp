package com.moneydance.modules.features.mcpserver.utils;

import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class PagedResultTest {

    private JsonArrayBuilder rows(int count) {
        JsonArrayBuilder items = new JsonArrayBuilder();
        for (int i = 0; i < count; i++) items.addObject(new JsonObjectBuilder().put("i", i));
        return items;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(String json) {
        Object parsed = JsonParser.parse(json);
        assertTrue(parsed instanceof Map, "expected a JSON object, got: " + json);
        return (Map<String, Object>) parsed;
    }

    @Test
    void testReportsTheFullCountEvenWhenAPageIsReturned() {
        PageWindow page = PageWindow.fromParams("{\"limit\":2,\"offset\":0}", 500, 5000);
        Map<String, Object> result = asMap(PagedResult.of("transactions", rows(2), 3417, page).build());

        assertEquals(2, ((List<?>) result.get("transactions")).size());
        assertEquals(3417L, result.get("total_count"));
        assertEquals(2L, result.get("returned"));
        assertEquals(0L, result.get("offset"));
        assertEquals(2L, result.get("limit"));
        assertEquals(Boolean.TRUE, result.get("has_more"));
        assertEquals(Boolean.TRUE, result.get("truncated"));
    }

    @Test
    void testCompleteResultIsNotMarkedTruncated() {
        PageWindow page = PageWindow.fromParams("{}", 500, 5000);
        Map<String, Object> result = asMap(PagedResult.of("reminders", rows(3), 3, page).build());

        assertEquals(3L, result.get("total_count"));
        assertEquals(Boolean.FALSE, result.get("has_more"));
        assertEquals(Boolean.FALSE, result.get("truncated"));
    }

    @Test
    void testLastPageIsNotMarkedTruncated() {
        PageWindow page = PageWindow.fromParams("{\"limit\":2,\"offset\":2}", 500, 5000);
        Map<String, Object> result = asMap(PagedResult.of("transactions", rows(2), 4, page).build());

        assertEquals(2L, result.get("offset"));
        assertEquals(Boolean.FALSE, result.get("has_more"));
    }
}
