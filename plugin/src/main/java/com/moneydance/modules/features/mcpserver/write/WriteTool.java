package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.McpLogger;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.McpTool;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Base class for every tool that changes the data file.
 *
 * Each subclass only works out what it would do, as a {@link WritePlan}. This
 * class decides whether it is allowed to happen: writes must be unlocked, a
 * preview is returned unless the caller explicitly asks to apply, destructive
 * and bulk changes need the token their preview issued, the book is backed up
 * before the first change of a session, and the change itself runs on
 * Moneydance's own thread.
 */
public abstract class WriteTool implements McpTool {

    /** Shared across tools so a preview from one call can be confirmed by the next. */
    protected static final ConfirmationTokens TOKENS = new ConfirmationTokens();

    /** Above this many changes in one call, a preview has to be confirmed. */
    public static final int BULK_CONFIRMATION_THRESHOLD = 25;

    /**
     * Works out the change without making it. Throw {@link WriteException} with
     * a message the caller can act on if the request cannot be honoured.
     */
    protected abstract WritePlan plan(String paramsJson, AccountBook book) throws WriteException;

    /** JSON schema properties every write tool accepts. Subclasses splice this into their schema. */
    protected static String safetySchemaProperties() {
        return "\"dry_run\":{\"type\":\"boolean\",\"description\":\"Describe the change without making it. Defaults to true: a call that omits this returns a preview and changes nothing.\"},"
            + "\"confirmation_token\":{\"type\":\"string\",\"description\":\"The token returned by the matching dry run. Required for deletions, reconciles, and batches of more than " + BULK_CONFIRMATION_THRESHOLD + " changes.\"},"
            + "\"skip_backup\":{\"type\":\"boolean\",\"description\":\"Skip the automatic backup taken before the first change of a session. Defaults to false.\"}";
    }

    @Override
    public final String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("Moneydance context not available");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        if (!WriteAccess.isUnlocked()) {
            return errorResponse("Writing is locked. This server starts read-only. To allow changes, open "
                + "Moneydance, go to Extensions > AI Agent Bridge (MCP) and tick \"Allow AI agents to change "
                + "this file\". The lock comes back on when the data file is closed.");
        }

        boolean dryRun = boolParam(paramsJson, "dry_run", true);

        WritePlan plan;
        try {
            plan = plan(paramsJson, book);
        } catch (WriteException e) {
            return errorResponse(e.getMessage());
        } catch (Exception e) {
            McpLogger.log(getName() + " could not plan the change: " + e);
            return errorResponse("Could not work out the change: " + e);
        }

        boolean needsConfirmation = plan.requiresConfirmation() || plan.changeCount() > BULK_CONFIRMATION_THRESHOLD;

        if (dryRun) {
            return textResponse(preview(plan, needsConfirmation));
        }

        String token = JsonParser.getString(paramsJson, "confirmation_token");
        if (needsConfirmation) {
            // Checked but not used up yet: a backup that then fails must not cost
            // the caller their token.
            if (!TOKENS.verify(token, getName(), plan.describe())) {
                return errorResponse("This change needs confirming. Call " + getName() + " again with "
                    + "dry_run:true, check the preview, then pass the confirmation_token it returns. "
                    + "A token is good for one matching change within "
                    + (ConfirmationTokens.TTL_MILLIS / 60000) + " minutes; if the book has changed since the "
                    + "preview, take a fresh one.");
            }
        }

        String backupPath;
        try {
            backupPath = ensureBackup(book, boolParam(paramsJson, "skip_backup", false));
        } catch (Exception e) {
            return errorResponse("Refusing to write because the safety backup failed: " + e.getMessage()
                + ". Pass skip_backup:true to write anyway.");
        }

        if (needsConfirmation) TOKENS.consume(token, getName(), plan.describe());

        JsonObjectBuilder result;
        try {
            result = EdtRunner.runAndWait(plan::apply);
        } catch (WriteException e) {
            return errorResponse(e.getMessage());
        } catch (Exception e) {
            McpLogger.log(getName() + " failed while applying: " + e);
            return errorResponse("The change failed while being applied: " + e);
        }

        result.put("dry_run", false)
              .put("applied", true)
              .put("summary", plan.summary())
              .put("change_count", plan.changeCount());
        if (backupPath != null) result.put("backup", backupPath);

        return textResponse(result.build());
    }

    private String preview(WritePlan plan, boolean needsConfirmation) {
        JsonObjectBuilder preview = new JsonObjectBuilder()
            .put("dry_run", true)
            .put("applied", false)
            .putRaw("plan", plan.describe())
            .put("change_count", plan.changeCount())
            .put("requires_confirmation", needsConfirmation);

        if (needsConfirmation) {
            preview.put("confirmation_token", TOKENS.mint(getName(), plan.describe()))
                   .put("token_expires_in_seconds", ConfirmationTokens.TTL_MILLIS / 1000)
                   .put("next_step", "Nothing has changed yet. To apply, call " + getName()
                       + " again with the same arguments plus dry_run:false and this confirmation_token.");
        } else {
            preview.put("next_step", "Nothing has changed yet. To apply, call " + getName()
                + " again with the same arguments plus dry_run:false.");
        }
        return preview.build();
    }

    /**
     * Copies the data folder before the first change of a session.
     *
     * @return the archive path, or null if backups were skipped or one already exists
     */
    private String ensureBackup(AccountBook book, boolean skipBackup) throws Exception {
        if (skipBackup || WriteAccess.hasBackup()) return WriteAccess.backupPath();

        File folder = book.getRootFolder();
        if (folder == null) throw new IllegalStateException("the data folder could not be located");

        String stamp = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        File archive = BackupService.archiveFolder(folder, BackupService.defaultBackupDir(folder),
            Long.parseLong(stamp));

        WriteAccess.recordBackup(archive.getAbsolutePath());
        McpLogger.log("Backed up the data folder before the first write of this session");
        return archive.getAbsolutePath();
    }

    protected static boolean boolParam(String paramsJson, String key, boolean fallback) {
        String raw = JsonParser.getString(paramsJson, key);
        return raw == null ? fallback : Boolean.parseBoolean(raw);
    }

    protected static String requiredString(String paramsJson, String key) throws WriteException {
        String value = JsonParser.getString(paramsJson, key);
        if (value == null || value.trim().isEmpty()) {
            throw new WriteException("Missing required parameter: " + key);
        }
        return value.trim();
    }
}
