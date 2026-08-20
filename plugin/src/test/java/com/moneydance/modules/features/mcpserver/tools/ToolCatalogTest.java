package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.write.CommitReminderTool;
import com.moneydance.modules.features.mcpserver.write.CreateBackupTool;
import com.moneydance.modules.features.mcpserver.write.CreateReminderTool;
import com.moneydance.modules.features.mcpserver.write.CreateTransactionTool;
import com.moneydance.modules.features.mcpserver.write.CreateTransactionsTool;
import com.moneydance.modules.features.mcpserver.write.DeleteReminderTool;
import com.moneydance.modules.features.mcpserver.write.DeleteTransactionTool;
import com.moneydance.modules.features.mcpserver.write.ReconcileAccountTool;
import com.moneydance.modules.features.mcpserver.write.SetTransactionStatusTool;
import com.moneydance.modules.features.mcpserver.write.SkipReminderOccurrenceTool;
import com.moneydance.modules.features.mcpserver.write.UpdateReminderTool;
import com.moneydance.modules.features.mcpserver.write.UpdateTransactionTool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every tool the server offers has to describe itself well enough for an agent
 * to call it without guessing.
 */
public class ToolCatalogTest {

    private static List<McpTool> readTools() {
        return List.of(new PingTool("test"), new GetAccountsTool(), new GetCategoriesTool(),
            new GetNetWorthTool(), new GetTransactionsTool(), new GetInvestmentsTool(),
            new GetSecurityPricesTool(), new GetSecurityPerformanceTool(), new GetCurrenciesTool(),
            new GetRemindersTool(), new GetRemindersProjectionTool());
    }

    private static List<McpTool> writeTools() {
        return List.of(new CreateTransactionTool(), new CreateTransactionsTool(), new UpdateTransactionTool(),
            new DeleteTransactionTool(), new SetTransactionStatusTool(), new ReconcileAccountTool(),
            new CreateReminderTool(), new UpdateReminderTool(), new DeleteReminderTool(),
            new SkipReminderOccurrenceTool(), new CommitReminderTool());
    }

    private static List<McpTool> allTools() {
        List<McpTool> tools = new ArrayList<>(readTools());
        tools.addAll(writeTools());
        tools.add(new CreateBackupTool());
        return tools;
    }

    @Test
    void testEveryToolHasAUsableName() {
        Set<String> seen = new HashSet<>();
        for (McpTool tool : allTools()) {
            String name = tool.getName();
            assertNotNull(name);
            assertTrue(name.matches("[a-z][a-z0-9_]*"), "not a tool name: " + name);
            assertTrue(seen.add(name), "two tools are called " + name);
        }
    }

    @Test
    void testEveryToolExplainsItself() {
        for (McpTool tool : allTools()) {
            String description = tool.getDescription();
            assertNotNull(description, tool.getName() + " has no description");
            assertTrue(description.length() > 40, tool.getName() + " has a description too short to be useful");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void testEverySchemaIsValidJsonWithProperties() {
        for (McpTool tool : allTools()) {
            Object parsed = JsonParser.parse(tool.getInputSchema());
            assertTrue(parsed instanceof Map, tool.getName() + " has a schema that is not a JSON object");

            Map<String, Object> schema = (Map<String, Object>) parsed;
            assertEquals("object", schema.get("type"), tool.getName() + " schema type");
            assertTrue(schema.get("properties") instanceof Map,
                tool.getName() + " schema has no properties object");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void testEveryWriteToolOffersAPreviewAndAConfirmationToken() {
        for (McpTool tool : writeTools()) {
            Map<String, Object> schema = (Map<String, Object>) JsonParser.parse(tool.getInputSchema());
            Map<String, Object> properties = (Map<String, Object>) schema.get("properties");

            assertTrue(properties.containsKey("dry_run"), tool.getName() + " must offer dry_run");
            assertTrue(properties.containsKey("confirmation_token"),
                tool.getName() + " must accept a confirmation_token");
            assertTrue(properties.containsKey("skip_backup"), tool.getName() + " must offer skip_backup");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void testWriteToolsSayWhichFieldsTheyNeed() {
        for (McpTool tool : writeTools()) {
            Map<String, Object> schema = (Map<String, Object>) JsonParser.parse(tool.getInputSchema());
            assertTrue(schema.get("required") instanceof List,
                tool.getName() + " does not say which parameters are required");
        }
    }

    @Test
    void testReadToolsAreNotWriteTools() {
        for (McpTool tool : readTools()) {
            assertFalse(tool instanceof com.moneydance.modules.features.mcpserver.write.WriteTool,
                tool.getName() + " should not be a write tool");
        }
    }
}
