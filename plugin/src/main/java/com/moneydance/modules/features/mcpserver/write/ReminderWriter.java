package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.tools.ReminderFormatter;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.Map;

/**
 * Shared plumbing for the reminder write tools.
 */
final class ReminderWriter {

    private ReminderWriter() {
    }

    static void applyFrequency(Reminder reminder, ReminderFrequency frequency) {
        reminder.setRepeatDaily(frequency.repeatDaily);
        reminder.setRepeatWeekly(frequency.weeklyModifier, frequency.weeklyDays);
        reminder.setRepeatMonthly(frequency.monthlyModifier, frequency.monthlyDays);
        reminder.setRepeatYearly(frequency.yearly);
    }

    static String describeFrequency(ReminderFrequency frequency, int startDate) {
        return ReminderFormatter.describeFrequency(frequency.repeatDaily, frequency.weeklyModifier,
            frequency.weeklyDays, frequency.monthlyModifier, frequency.monthlyDays, frequency.yearly, startDate);
    }

    /**
     * Builds the transaction a reminder posts when it comes due.
     *
     * The reminder's own id is stamped on the template. Moneydance commits a
     * reminder by copying its template, so that stamp travels onto every
     * transaction the reminder ever posts, which is what lets get_transactions
     * report created_by_reminder_id.
     */
    static ParentTxn buildTemplate(AccountBook book, TransactionRequest request, Account account,
                                   String reminderId, boolean stampReminderId) throws WriteException {
        ParentTxn template = TransactionBuilder.buildTxn(book, request, account);
        if (stampReminderId && reminderId != null) {
            template.setParameter(GetTransactionsTool.PARAM_REMINDER_ID, reminderId);
        }
        return template;
    }

    /** Reads the transaction template fields out of a reminder request, if it has any. */
    static boolean hasTemplateFields(Map<String, Object> params) {
        return params.containsKey("account_id") || params.containsKey("amount")
            || params.containsKey("category_id") || params.containsKey("splits");
    }

    static JsonObjectBuilder describeTemplate(AccountBook book, TransactionRequest request, Account account) {
        int places = TransactionBuilder.decimalPlacesOf(account);
        JsonObjectBuilder template = new JsonObjectBuilder()
            .put("account", account.getFullAccountName())
            .put("account_id", account.getUUID())
            .put("payee", request.payee)
            .put("amount", MoneyParser.format(request.amountMinor, places));

        com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder splits =
            new com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder();
        for (TransactionRequest.SplitRequest split : request.splits) {
            Account category = book.getAccountByUUID(split.categoryId);
            splits.addObject(new JsonObjectBuilder()
                .put("category", category != null ? category.getFullAccountName() : split.categoryId)
                .put("amount", MoneyParser.format(split.amountMinor, places)));
        }
        template.putArray("splits", splits);
        return template;
    }

    /**
     * Where a reminder's "dealt with up to" date lands after committing an
     * occurrence. Moneydance keeps one date rather than a list, so it is a
     * high-water mark: backfilling a missed occurrence from months ago must not
     * pull it backwards, which would make every occurrence in between due again.
     */
    static int advanceAcknowledgement(int previous, int committed) {
        return Math.max(previous, committed);
    }

    /** Whether committing this occurrence moves the mark at all. */
    static boolean movesAcknowledgement(int previous, int committed) {
        return committed > previous;
    }

    static Reminder requireReminder(AccountBook book, String id) throws WriteException {
        for (Reminder reminder : book.getReminders().getAllReminders()) {
            if (reminder != null && id.equals(reminder.getUUID())) return reminder;
        }
        throw new WriteException("No reminder with id " + id + ". Ids come from get_reminders.");
    }

    /**
     * Checks that a date is one the reminder actually falls due on.
     */
    static void requireOccurrence(Reminder reminder, int dateInt, String what) throws WriteException {
        boolean occurs = !com.moneydance.modules.features.mcpserver.tools.GetRemindersProjectionTool
            .occurrencesBetween(reminder, dateInt, dateInt).isEmpty();
        if (!occurs) {
            throw new WriteException(reminder.getDescription() + " does not fall due on "
                + DateUtil.encodeIsoDate(dateInt) + ", so there is nothing to " + what
                + ". Use get_reminders_projection to see its dates, or pass force true.");
        }
    }
}
