package com.moneydance.modules.features.mcpserver.write;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Moneydance records what a reminder has dealt with as one date, not a list, so
 * that date is a high-water mark. Posting a missed occurrence from the past must
 * not drag it backwards: everything between would become due again, and a
 * reminder with auto-commit turned on would post it all a second time.
 */
public class ReminderAcknowledgementTest {

    @Test
    void testCommittingTheNextOccurrenceMovesTheMarkForward() {
        assertEquals(20260821, ReminderWriter.advanceAcknowledgement(20260814, 20260821));
    }

    @Test
    void testCommittingAMissedPastOccurrenceLeavesTheMarkWhereItIs() {
        assertEquals(20260814, ReminderWriter.advanceAcknowledgement(20260814, 20260501));
    }

    @Test
    void testCommittingTheSameDateTwiceIsStable() {
        assertEquals(20260814, ReminderWriter.advanceAcknowledgement(20260814, 20260814));
    }

    @Test
    void testAReminderThatHasNeverBeenCommittedTakesTheCommittedDate() {
        assertEquals(20260501, ReminderWriter.advanceAcknowledgement(0, 20260501));
    }

    @Test
    void testTheMarkOnlyMovesWhenTheCommitIsLater() {
        assertFalse(ReminderWriter.movesAcknowledgement(20260814, 20260501));
        assertFalse(ReminderWriter.movesAcknowledgement(20260814, 20260814));
        assertTrue(ReminderWriter.movesAcknowledgement(20260814, 20260821));
        assertTrue(ReminderWriter.movesAcknowledgement(0, 20260501));
    }
}
