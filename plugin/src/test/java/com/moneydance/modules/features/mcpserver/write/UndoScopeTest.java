package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.Reminder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Recording undo history is a courtesy, not part of the write. Anything that goes
 * wrong here has to stay quiet, because by the time it runs the data file has
 * already been changed and throwing would report a successful write as a failure.
 */
public class UndoScopeTest {

    @Test
    void testAnItemThatCannotBeSnapshottedDoesNotBreakTheWrite() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Rent");

        assertDoesNotThrow(() -> UndoScope.recordModification(book, null, reminder),
            "a null before-state costs the undo entry, not the write");
    }

    @Test
    void testNullsAreTolerated() {
        assertDoesNotThrow(() -> UndoScope.recordModification(null, null, null));
        assertDoesNotThrow(() -> UndoScope.recordCreations(null, java.util.List.of()));
        assertDoesNotThrow(() -> UndoScope.recordDeletions(null, java.util.List.of()));
    }

    @Test
    void testSnapshottingAReminderReportsFailureAsNullRatherThanThrowing() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Rent");

        assertDoesNotThrow(() -> UndoScope.snapshot(reminder));
    }
}
