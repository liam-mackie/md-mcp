package com.moneydance.modules.features.mcpserver;

import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.ToolRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class McpProtocolHandlerTest {

    @Test
    void testHandlePing() {
        McpProtocolHandler handler = new McpProtocolHandler(null, new ToolRegistry(), new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{\"jsonrpc\":\"2.0\",\"method\":\"ping\",\"id\":1}";
        String response = handler.handleRequest(request);
        
        assertEquals("2.0", JsonParser.getString(response, "jsonrpc"));
        assertEquals("1", JsonParser.getValue(response, "id"));
        assertNotNull(JsonParser.getValue(response, "result"));
    }

    @Test
    void testHandleInitialize() {
        McpProtocolHandler handler = new McpProtocolHandler(null, new ToolRegistry(), new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{\"jsonrpc\":\"2.0\",\"method\":\"initialize\",\"id\":\"abc\"}";
        String response = handler.handleRequest(request);
        
        assertEquals("\"abc\"", JsonParser.getValue(response, "id"));
        String result = JsonParser.getValue(response, "result");
        assertEquals("2024-11-05", JsonParser.getString(result, "protocolVersion"));
    }

    @Test
    void testHandleUnknownMethod() {
        McpProtocolHandler handler = new McpProtocolHandler(null, new ToolRegistry(), new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{\"jsonrpc\":\"2.0\",\"method\":\"unknown\",\"id\":99}";
        String response = handler.handleRequest(request);
        
        String error = JsonParser.getValue(response, "error");
        assertNotNull(error);
        assertEquals("-32601", JsonParser.getValue(error, "code"));
    }

    @Test
    void testHandleNotification() {
        McpProtocolHandler handler = new McpProtocolHandler(null, new ToolRegistry(), new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}";
        String response = handler.handleRequest(request);
        assertNotNull(response);
        assertEquals(0, response.length());
    }

    @Test
    void testHandleMalformedJson() {
        McpProtocolHandler handler = new McpProtocolHandler(null, new ToolRegistry(), new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{invalid";
        String response = handler.handleRequest(request);
        assertNotNull(response);
        String error = JsonParser.getValue(response, "error");
        assertNotNull(error);
        assertEquals("-32603", JsonParser.getValue(error, "code"));
        String id = JsonParser.getValue(response, "id");
        assertEquals("\"-1\"", id);
    }

    @Test
    void testHandleInternalErrorWithValidId() {
        McpProtocolHandler handler = new McpProtocolHandler(null, null, new com.moneydance.modules.features.mcpserver.resources.ResourceRegistry());
        String request = "{\"jsonrpc\":\"2.0\",\"method\":\"tools/call\",\"id\":\"valid-id-123\",\"params\":{\"name\":\"get_accounts\"}}";
        String response = handler.handleRequest(request);
        assertNotNull(response);
        String id = JsonParser.getValue(response, "id");
        assertEquals("\"valid-id-123\"", id);
        String error = JsonParser.getValue(response, "error");
        assertNotNull(error);
        assertEquals("-32603", JsonParser.getValue(error, "code"));
    }
}
