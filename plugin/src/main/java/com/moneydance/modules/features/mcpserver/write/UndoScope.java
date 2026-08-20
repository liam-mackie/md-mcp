package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.UndoManagerInterface;
import com.moneydance.modules.features.mcpserver.McpLogger;

import java.util.List;

/**
 * Records a batch of changes as one entry in Moneydance's undo history, so a
 * bulk write can be taken back from the Edit menu in a single step.
 *
 * The change itself has already happened by the time these are called; failing
 * to record it costs the user their undo entry, not their data, so problems are
 * logged rather than thrown.
 */
public final class UndoScope {

    private UndoScope() {
    }

    /**
     * A copy of an item as it stands, to record what a change is being made from.
     * Returns null if the copy cannot be taken, which costs the undo entry rather
     * than the change.
     */
    public static MoneydanceSyncableItem snapshot(MoneydanceSyncableItem item) {
        try {
            return item == null ? null : item.duplicate();
        } catch (Throwable t) {
            McpLogger.log("Could not snapshot an item for the undo history: " + t);
            return null;
        }
    }

    public static void recordCreations(AccountBook book, List<? extends MoneydanceSyncableItem> created) {
        UndoManagerInterface undo = undoManager(book);
        if (undo == null || created.isEmpty()) return;
        try {
            undo.addItems(created);
        } catch (Throwable t) {
            McpLogger.log("Could not add " + created.size() + " new items to the undo history: " + t);
        }
    }

    /**
     * Records one changed item. A before-state of null — which is what a snapshot
     * that could not be taken looks like — costs the undo entry and nothing else.
     */
    public static void recordModification(AccountBook book, MoneydanceSyncableItem before,
                                          MoneydanceSyncableItem after) {
        if (after == null) return;
        if (before == null) {
            McpLogger.log("No before-state available, so this change gets no undo entry");
            return;
        }
        recordModifications(book, List.of(before), List.of(after));
    }

    /**
     * @param before snapshots taken before the change, one per changed item
     * @param after the changed items themselves, in the same order
     */
    public static void recordModifications(AccountBook book,
                                           List<? extends MoneydanceSyncableItem> before,
                                           List<? extends MoneydanceSyncableItem> after) {
        UndoManagerInterface undo = undoManager(book);
        if (undo == null || after.isEmpty()) return;
        if (before.size() != after.size() || before.contains(null)) {
            McpLogger.log("Skipping the undo entry: the before and after states do not line up");
            return;
        }
        try {
            undo.modifyItems(before, after);
        } catch (Throwable t) {
            McpLogger.log("Could not add " + after.size() + " modified items to the undo history: " + t);
        }
    }

    public static void recordDeletions(AccountBook book, List<? extends MoneydanceSyncableItem> deleted) {
        UndoManagerInterface undo = undoManager(book);
        if (undo == null || deleted.isEmpty()) return;
        try {
            undo.deleteItems(deleted);
        } catch (Throwable t) {
            McpLogger.log("Could not add " + deleted.size() + " deleted items to the undo history: " + t);
        }
    }

    private static UndoManagerInterface undoManager(AccountBook book) {
        try {
            return book == null ? null : book.getUndoManager();
        } catch (Throwable t) {
            return null;
        }
    }
}
