package com.moneydance.modules.features.mcpserver.write;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

public class BackupServiceTest {

    private void write(Path path, String content) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    @Test
    void testCopiesTheWholeBookFolderIntoOneArchive(@TempDir Path tmp) throws Exception {
        Path book = tmp.resolve("My Finances.moneydance");
        write(book.resolve("root.mdinternal"), "root");
        write(book.resolve("safe/00001.txn"), "txn");

        File archive = BackupService.archiveFolder(book.toFile(), tmp.resolve("backups").toFile(), 20250421153000L);

        assertTrue(archive.exists());
        assertTrue(archive.getName().startsWith("My Finances.moneydance"), archive.getName());
        assertTrue(archive.getName().endsWith(".zip"), archive.getName());

        List<String> entries = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive)) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) entries.add(entry.getName());
        }
        assertTrue(entries.contains("root.mdinternal"), entries.toString());
        assertTrue(entries.contains("safe/00001.txn"), entries.toString());
    }

    @Test
    void testArchiveNameCarriesTheTimestampSoBackupsDoNotOverwriteEachOther(@TempDir Path tmp) throws Exception {
        Path book = tmp.resolve("book.moneydance");
        write(book.resolve("root.mdinternal"), "root");

        File first = BackupService.archiveFolder(book.toFile(), tmp.resolve("backups").toFile(), 20250421153000L);
        File second = BackupService.archiveFolder(book.toFile(), tmp.resolve("backups").toFile(), 20250422090000L);

        assertNotEquals(first.getName(), second.getName());
        assertTrue(first.exists() && second.exists());
    }

    @Test
    void testRefusesToArchiveSomethingThatIsNotThere(@TempDir Path tmp) {
        File missing = tmp.resolve("nope").toFile();
        assertThrows(java.io.IOException.class,
            () -> BackupService.archiveFolder(missing, tmp.resolve("backups").toFile(), 1L));
    }

    @Test
    void testDefaultDestinationSitsBesideTheBook(@TempDir Path tmp) throws Exception {
        Path book = tmp.resolve("book.moneydance");
        write(book.resolve("root.mdinternal"), "root");

        File destination = BackupService.defaultBackupDir(book.toFile());
        assertEquals(tmp.resolve("moneydance-mcp-backups").toFile(), destination);
    }
}
