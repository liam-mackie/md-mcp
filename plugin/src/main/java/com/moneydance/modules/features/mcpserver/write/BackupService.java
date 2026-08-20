package com.moneydance.modules.features.mcpserver.write;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Takes a copy of the Moneydance data folder before anything is written to it.
 *
 * The folder is copied verbatim into a zip: whatever encryption Moneydance
 * applied to the files is preserved, because the bytes are never decoded. To
 * restore, close Moneydance and unzip the archive back over the data folder.
 */
public final class BackupService {

    private BackupService() {
    }

    /** Where backups go when the caller does not name a directory: beside the data folder. */
    public static File defaultBackupDir(File bookFolder) {
        File parent = bookFolder.getAbsoluteFile().getParentFile();
        return new File(parent, "moneydance-mcp-backups");
    }

    /**
     * Copies a folder into a timestamped zip.
     *
     * @param source the Moneydance data folder
     * @param targetDir directory to write the archive into; created if missing
     * @param timestamp a YYYYMMDDHHMMSS stamp used in the file name
     */
    public static File archiveFolder(File source, File targetDir, long timestamp) throws IOException {
        if (source == null || !source.isDirectory()) {
            throw new IOException("Not a Moneydance data folder: " + source);
        }
        if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
            throw new IOException("Could not create the backup directory: " + targetDir);
        }

        File archive = new File(targetDir, source.getName() + "-" + timestamp + ".zip");
        Path root = source.toPath();

        try (OutputStream out = new FileOutputStream(archive);
             ZipOutputStream zip = new ZipOutputStream(out)) {
            for (File file : filesUnder(source)) {
                String entryName = root.relativize(file.toPath()).toString().replace(File.separatorChar, '/');
                zip.putNextEntry(new ZipEntry(entryName));
                Files.copy(file.toPath(), zip);
                zip.closeEntry();
            }
        } catch (IOException e) {
            archive.delete();
            throw e;
        }

        return archive;
    }

    private static List<File> filesUnder(File folder) {
        List<File> files = new ArrayList<>();
        File[] children = folder.listFiles();
        if (children == null) return files;

        Arrays.sort(children);
        for (File child : children) {
            if (child.isDirectory()) files.addAll(filesUnder(child));
            else if (child.isFile()) files.add(child);
        }
        return files;
    }
}
