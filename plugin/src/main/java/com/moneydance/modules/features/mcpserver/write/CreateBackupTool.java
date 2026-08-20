package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.McpTool;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Implementation of the 'create_backup' tool.
 *
 * Reads the data folder and writes a copy elsewhere; it never changes the book,
 * so it works whether or not writing has been unlocked.
 */
public class CreateBackupTool implements McpTool {

    @Override
    public String getName() {
        return "create_backup";
    }

    @Override
    public String getDescription() {
        return "Copies the Moneydance data folder into a timestamped zip. One is taken automatically before the "
            + "first change of a session, so this is for taking another on purpose. The files are copied byte for "
            + "byte, so an encrypted data file stays encrypted. To restore: quit Moneydance and unzip the archive "
            + "over the data folder.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"target_dir\":{\"type\":\"string\",\"description\":\"Where to write the archive. Defaults to a moneydance-mcp-backups folder beside the data file.\"}"
            + "},\"description\":\"Returns {path, bytes, data_folder, taken_at}.\"}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("Moneydance context not available");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        File folder = book.getRootFolder();
        if (folder == null) return errorResponse("The Moneydance data folder could not be located");

        String targetDir = JsonParser.getString(paramsJson, "target_dir");
        File destination = (targetDir == null || targetDir.trim().isEmpty())
            ? BackupService.defaultBackupDir(folder)
            : new File(targetDir.trim());

        String stamp = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        try {
            File archive = BackupService.archiveFolder(folder, destination, Long.parseLong(stamp));
            WriteAccess.recordBackup(archive.getAbsolutePath());

            return textResponse(new JsonObjectBuilder()
                .put("path", archive.getAbsolutePath())
                .put("bytes", archive.length())
                .put("data_folder", folder.getAbsolutePath())
                .put("taken_at", stamp)
                .build());
        } catch (Exception e) {
            return errorResponse("Backup failed: " + e.getMessage());
        }
    }
}
