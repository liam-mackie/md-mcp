package com.moneydance.modules.features.mcpserver.tools;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class GetCategoriesToolTest {

    @Test
    void testMetadata() {
        GetCategoriesTool tool = new GetCategoriesTool();
        assertEquals("get_categories", tool.getName());
        assertTrue(tool.getDescription().contains("income and expense categories"));
        assertTrue(tool.getDescription().contains("category_id"),
            "the write tools need category ids, so this tool has to say it supplies them");
    }
}
