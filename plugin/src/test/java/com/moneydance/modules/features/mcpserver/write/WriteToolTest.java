package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.apps.md.controller.FeatureModule;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class WriteToolTest {

    private final AtomicInteger applied = new AtomicInteger();

    /** A write tool that changes nothing, so the safety rules can be exercised on their own. */
    private class SampleWriteTool extends WriteTool {
        private final boolean destructive;
        private final int changes;
        /** Where in the apply step to blow up: never, before the change, or after it. */
        private String failAt = "never";

        SampleWriteTool(boolean destructive, int changes) {
            this.destructive = destructive;
            this.changes = changes;
        }

        SampleWriteTool failingAfterTheChange() {
            this.failAt = "after";
            return this;
        }

        SampleWriteTool failingBeforeTheChange() {
            this.failAt = "before";
            return this;
        }

        @Override public String getName() { return "sample_write"; }
        @Override public String getDescription() { return "test double"; }
        @Override public String getInputSchema() { return "{\"type\":\"object\",\"properties\":{" + safetySchemaProperties() + "}}"; }

        @Override
        protected WritePlan plan(String paramsJson, AccountBook book) {
            JsonArrayBuilder items = new JsonArrayBuilder();
            for (int i = 0; i < changes; i++) {
                items.addObject(new JsonObjectBuilder().put("action", "create").put("payee",
                    JsonParser.getString(paramsJson, "payee")));
            }
            return new WritePlan("would change " + changes, items, destructive,
                progress -> {
                    if ("before".equals(failAt)) throw new IllegalStateException("could not start");
                    applied.incrementAndGet();
                    progress.mark();
                    if ("after".equals(failAt)) throw new NullPointerException("while building the response");
                    return new JsonObjectBuilder().put("ok", true);
                });
        }
    }

    private static final FeatureModuleContext CONTEXT = new FeatureModuleContext() {
        private final AccountBook book = AccountBook.fakeAccountBook();
        @Override public Account getRootAccount() { return book.getRootAccount(); }
        @Override public AccountBook getCurrentAccountBook() { return book; }
        @Override public String getVersion() { return "test"; }
        @Override public int getBuild() { return 0; }
        @Override public void showURL(String url) { }
        @Override public void registerFeature(FeatureModule m, String s, java.awt.Image i, String t) { }
        @Override public void registerHomePageView(FeatureModule m, com.moneydance.apps.md.view.HomePageView v) { }
        @Override public void registerAccountEditor(FeatureModule m, int t, com.moneydance.apps.md.extensionapi.AccountEditor e) { }
    };

    @BeforeEach
    void unlock() {
        WriteAccess.reset();
        WriteAccess.unlock();
        applied.set(0);
    }

    @AfterEach
    void relock() {
        WriteAccess.reset();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> resultOf(String response) {
        Map<String, Object> envelope = (Map<String, Object>) JsonParser.parse(response);
        java.util.List<Object> content = (java.util.List<Object>) envelope.get("content");
        Map<String, Object> first = (Map<String, Object>) content.get(0);
        Object parsed = JsonParser.parse((String) first.get("text"));
        assertTrue(parsed instanceof Map, "expected a JSON object, got: " + first.get("text"));
        return (Map<String, Object>) parsed;
    }

    private boolean isError(String response) {
        Map<String, Object> envelope = (Map<String, Object>) JsonParser.parse(response);
        return Boolean.TRUE.equals(envelope.get("isError"));
    }

    private String textOf(String response) {
        Map<String, Object> envelope = (Map<String, Object>) JsonParser.parse(response);
        java.util.List<Object> content = (java.util.List<Object>) envelope.get("content");
        return (String) ((Map<String, Object>) content.get(0)).get("text");
    }

    @Test
    void testNothingIsWrittenWhileWritesAreLocked() {
        WriteAccess.lock();
        String response = new SampleWriteTool(false, 1)
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        assertTrue(isError(response));
        assertTrue(textOf(response).contains("locked"), textOf(response));
        assertEquals(0, applied.get());
    }

    @Test
    void testACallWithoutDryRunOnlyPreviews() {
        String response = new SampleWriteTool(false, 1).execute("{\"payee\":\"Woolworths\"}", CONTEXT);

        Map<String, Object> result = resultOf(response);
        assertEquals(Boolean.TRUE, result.get("dry_run"));
        assertEquals(Boolean.FALSE, result.get("applied"));
        assertEquals(0, applied.get(), "a preview must not change anything");
        assertTrue(String.valueOf(result.get("next_step")).contains("dry_run:false"));
    }

    @Test
    void testThePreviewDescribesTheChange() {
        String response = new SampleWriteTool(false, 2).execute("{\"payee\":\"Woolworths\"}", CONTEXT);

        Map<String, Object> result = resultOf(response);
        Map<String, Object> plan = (Map<String, Object>) result.get("plan");
        assertEquals("would change 2", plan.get("summary"));
        assertEquals(2, ((java.util.List<?>) plan.get("changes")).size());
        assertEquals(2L, result.get("change_count"));
    }

    @Test
    void testAnOrdinarySmallChangeAppliesWithoutAToken() {
        String response = new SampleWriteTool(false, 1)
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        Map<String, Object> result = resultOf(response);
        assertEquals(Boolean.TRUE, result.get("applied"));
        assertEquals(1, applied.get());
    }

    @Test
    void testADestructiveChangeIsRefusedWithoutAToken() {
        String response = new SampleWriteTool(true, 1)
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        assertTrue(isError(response));
        assertTrue(textOf(response).contains("confirm"), textOf(response));
        assertEquals(0, applied.get());
    }

    @Test
    void testADestructiveChangeAppliesWithTheTokenFromItsPreview() {
        SampleWriteTool tool = new SampleWriteTool(true, 1);
        Map<String, Object> preview = resultOf(tool.execute("{\"payee\":\"Woolworths\"}", CONTEXT));
        String token = (String) preview.get("confirmation_token");
        assertNotNull(token, "a destructive preview must issue a token");

        Map<String, Object> result = resultOf(tool.execute(
            "{\"payee\":\"Woolworths\",\"dry_run\":false,\"skip_backup\":true,\"confirmation_token\":\"" + token + "\"}",
            CONTEXT));

        assertEquals(Boolean.TRUE, result.get("applied"));
        assertEquals(1, applied.get());
    }

    @Test
    void testATokenDoesNotAuthoriseADifferentChange() {
        SampleWriteTool tool = new SampleWriteTool(true, 1);
        Map<String, Object> preview = resultOf(tool.execute("{\"payee\":\"Woolworths\"}", CONTEXT));
        String token = (String) preview.get("confirmation_token");

        String response = tool.execute(
            "{\"payee\":\"Someone else\",\"dry_run\":false,\"skip_backup\":true,\"confirmation_token\":\"" + token + "\"}",
            CONTEXT);

        assertTrue(isError(response), "the preview was for a different payee");
        assertEquals(0, applied.get());
    }

    @Test
    void testATokenCannotBeReplayed() {
        SampleWriteTool tool = new SampleWriteTool(true, 1);
        String token = (String) resultOf(tool.execute("{\"payee\":\"Woolworths\"}", CONTEXT)).get("confirmation_token");
        String args = "{\"payee\":\"Woolworths\",\"dry_run\":false,\"skip_backup\":true,\"confirmation_token\":\"" + token + "\"}";

        tool.execute(args, CONTEXT);
        String second = tool.execute(args, CONTEXT);

        assertTrue(isError(second), "a token must not apply the same change twice");
        assertEquals(1, applied.get());
    }

    @Test
    void testABigBatchNeedsConfirmingEvenWhenItIsNotDestructive() {
        String response = new SampleWriteTool(false, WriteTool.BULK_CONFIRMATION_THRESHOLD + 1)
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        assertTrue(isError(response));
        assertEquals(0, applied.get());
    }

    @Test
    void testAFailedBackupStopsTheWrite() {
        // The fake book has no folder on disk, so the backup cannot be taken.
        String response = new SampleWriteTool(false, 1).execute("{\"dry_run\":false}", CONTEXT);

        assertTrue(isError(response));
        assertTrue(textOf(response).contains("backup"), textOf(response));
        assertEquals(0, applied.get(), "nothing may be written without a backup");
    }

    @Test
    void testAFailureAfterTheChangeIsNotReportedAsAFailedWrite() {
        String response = new SampleWriteTool(false, 1).failingAfterTheChange()
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        assertEquals(1, applied.get(), "the change did happen");
        assertFalse(isError(response),
            "reporting a change that landed as an error invites a retry that applies it twice");

        Map<String, Object> result = resultOf(response);
        assertEquals(Boolean.TRUE, result.get("applied"));
        assertNotNull(result.get("warning"), "the caller has to be told the response is incomplete");
        assertTrue(String.valueOf(result.get("warning")).toLowerCase().contains("retry"),
            "and told not to retry: " + result.get("warning"));
    }

    @Test
    void testAFailureBeforeTheChangeIsStillAnError() {
        String response = new SampleWriteTool(false, 1).failingBeforeTheChange()
            .execute("{\"dry_run\":false,\"skip_backup\":true}", CONTEXT);

        assertEquals(0, applied.get());
        assertTrue(isError(response));
    }
}
