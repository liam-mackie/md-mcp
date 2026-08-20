package com.moneydance.modules.features.mcpserver.write;

/**
 * Whether this server is allowed to change the data file, and what it has done
 * to protect the file so far.
 *
 * Writes are locked when the plugin loads and stay locked until somebody ticks
 * the box in the Moneydance dashboard. Closing or opening a data file locks them
 * again: an unlock is deliberately short-lived and never persisted, so a stray
 * agent cannot find the door open after a restart.
 */
public final class WriteAccess {

    private static volatile boolean unlocked = false;
    private static volatile String backupPath = null;

    private WriteAccess() {
    }

    public static boolean isUnlocked() {
        return unlocked;
    }

    public static void unlock() {
        unlocked = true;
    }

    public static void lock() {
        unlocked = false;
    }

    /** Called when a data file is opened or closed. */
    public static synchronized void reset() {
        unlocked = false;
        backupPath = null;
    }

    public static boolean hasBackup() {
        return backupPath != null;
    }

    public static String backupPath() {
        return backupPath;
    }

    public static void recordBackup(String path) {
        backupPath = path;
    }
}
