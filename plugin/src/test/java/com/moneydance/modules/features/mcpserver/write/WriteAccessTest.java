package com.moneydance.modules.features.mcpserver.write;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class WriteAccessTest {

    @BeforeEach
    @AfterEach
    void reset() {
        WriteAccess.reset();
    }

    @Test
    void testWritesAreLockedUntilSomebodyUnlocksThem() {
        assertFalse(WriteAccess.isUnlocked(), "the server must start read-only");
    }

    @Test
    void testUnlockingAndRelocking() {
        WriteAccess.unlock();
        assertTrue(WriteAccess.isUnlocked());

        WriteAccess.lock();
        assertFalse(WriteAccess.isUnlocked());
    }

    @Test
    void testClosingTheDataFileRelocks() {
        WriteAccess.unlock();
        WriteAccess.reset();
        assertFalse(WriteAccess.isUnlocked(), "opening or closing a file must not carry an unlock over");
    }

    @Test
    void testBackupIsRememberedForTheSession() {
        assertFalse(WriteAccess.hasBackup());
        assertNull(WriteAccess.backupPath());

        WriteAccess.recordBackup("/tmp/book-backup.zip");

        assertTrue(WriteAccess.hasBackup());
        assertEquals("/tmp/book-backup.zip", WriteAccess.backupPath());
    }

    @Test
    void testBackupIsForgottenWhenTheFileChanges() {
        WriteAccess.recordBackup("/tmp/book-backup.zip");
        WriteAccess.reset();
        assertFalse(WriteAccess.hasBackup());
    }
}
