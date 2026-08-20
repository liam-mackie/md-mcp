package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * One transaction as asked for by a caller, checked over before anything is built.
 *
 * Amounts are stated the way the register shows them: the effect on the account
 * being posted to, so money leaving an account is negative. Each split says what
 * that part of the transaction does to the same account, and the splits have to
 * add up to the transaction amount — a checksum that turns a sign mistake into a
 * refusal instead of a wrong entry.
 *
 * Holds no Moneydance objects, so the whole rule set is unit testable.
 */
public final class TransactionRequest {

    public static final class SplitRequest {
        public final String categoryId;
        /** Effect on the account being posted to, in minor units. */
        public final long amountMinor;
        /** Amount in the category's own currency, when the caller pinned it down. Null otherwise. */
        public final String categoryAmountText;
        public final String memo;
        public final List<String> tags;

        SplitRequest(String categoryId, long amountMinor, String categoryAmountText, String memo,
                     List<String> tags) {
            this.categoryId = categoryId;
            this.amountMinor = amountMinor;
            this.categoryAmountText = categoryAmountText;
            this.memo = memo;
            this.tags = Collections.unmodifiableList(tags);
        }
    }

    public final String accountId;
    public final int dateInt;
    public final String payee;
    public final String memo;
    public final String chequeNumber;
    public final String externalId;
    public final byte status;
    /** Effect on the account being posted to, in minor units. */
    public final long amountMinor;
    public final List<SplitRequest> splits;
    public final List<String> tags;

    private TransactionRequest(String accountId, int dateInt, String payee, String memo, String chequeNumber,
                               String externalId, byte status, long amountMinor,
                               List<SplitRequest> splits, List<String> tags) {
        this.accountId = accountId;
        this.dateInt = dateInt;
        this.payee = payee;
        this.memo = memo;
        this.chequeNumber = chequeNumber;
        this.externalId = externalId;
        this.status = status;
        this.amountMinor = amountMinor;
        this.splits = Collections.unmodifiableList(splits);
        this.tags = Collections.unmodifiableList(tags);
    }

    /**
     * @param item the parsed request
     * @param decimalPlaces decimal places of the account's currency
     * @param defaultAccountId account to post to when the item does not name one
     */
    public static TransactionRequest parse(Map<String, Object> item, int decimalPlaces, String defaultAccountId)
            throws WriteException {
        if (item == null) throw new WriteException("Missing transaction");

        String accountId = text(item, "account_id");
        if (isBlank(accountId)) accountId = defaultAccountId;
        if (isBlank(accountId)) throw new WriteException("Missing required parameter: account_id");

        String dateText = text(item, "date");
        if (isBlank(dateText)) throw new WriteException("Missing required parameter: date");
        int dateInt = DateUtil.decodeIsoDate(dateText.trim());
        if (dateInt <= 0) throw new WriteException("Date must be written as YYYY-MM-DD, got: " + dateText);

        String payee = text(item, "payee");
        if (isBlank(payee)) throw new WriteException("Missing required parameter: payee");

        String amountText = text(item, "amount");
        if (isBlank(amountText)) throw new WriteException("Missing required parameter: amount");
        long amountMinor = money(amountText, decimalPlaces, "amount");

        byte status = parseStatus(text(item, "status"));
        List<SplitRequest> splits = parseSplits(item, decimalPlaces, amountMinor);

        return new TransactionRequest(accountId.trim(), dateInt, payee.trim(), trimmed(text(item, "memo")),
            trimmed(text(item, "cheque_number")), trimmed(text(item, "external_id")),
            status, amountMinor, splits, parseTags(item));
    }

    private static List<SplitRequest> parseSplits(Map<String, Object> item, int decimalPlaces, long amountMinor)
            throws WriteException {
        String categoryId = text(item, "category_id");
        Object rawSplits = item.get("splits");

        if (!isBlank(categoryId) && rawSplits != null) {
            throw new WriteException("Give either category_id or splits, not both.");
        }

        List<SplitRequest> splits = new ArrayList<>();

        if (!isBlank(categoryId)) {
            splits.add(new SplitRequest(categoryId.trim(), amountMinor, null, null, new ArrayList<>()));
            return splits;
        }

        if (!(rawSplits instanceof List) || ((List<?>) rawSplits).isEmpty()) {
            throw new WriteException("A transaction needs somewhere for the money to go: pass category_id, "
                + "or a splits array of {category_id, amount}.");
        }

        long total = 0;
        int index = 0;
        for (Object raw : (List<?>) rawSplits) {
            if (!(raw instanceof Map)) throw new WriteException("Split " + index + " is not an object");
            @SuppressWarnings("unchecked")
            Map<String, Object> split = (Map<String, Object>) raw;

            String splitCategory = text(split, "category_id");
            if (isBlank(splitCategory)) {
                throw new WriteException("Split " + index + " is missing category_id");
            }
            String splitAmountText = text(split, "amount");
            if (isBlank(splitAmountText)) {
                throw new WriteException("Split " + index + " is missing amount");
            }

            long splitAmount = money(splitAmountText, decimalPlaces, "split " + index + " amount");
            total += splitAmount;
            splits.add(new SplitRequest(splitCategory.trim(), splitAmount,
                trimmed(text(split, "category_amount")), trimmed(text(split, "memo")), parseTags(split)));
            index++;
        }

        if (total != amountMinor) {
            throw new WriteException("The splits add up to " + MoneyParser.format(total, decimalPlaces)
                + " but the transaction amount is " + MoneyParser.format(amountMinor, decimalPlaces)
                + ". Both are stated as the effect on the account being posted to, so money leaving the "
                + "account is negative on the transaction and on every split.");
        }
        return splits;
    }

    private static List<String> parseTags(Map<String, Object> item) {
        List<String> tags = new ArrayList<>();
        Object raw = item.get("tags");
        if (raw instanceof List) {
            for (Object tag : (List<?>) raw) {
                if (tag == null) continue;
                String text = String.valueOf(tag).trim();
                if (!text.isEmpty()) tags.add(text);
            }
        }
        return tags;
    }

    static byte parseStatus(String status) throws WriteException {
        if (isBlank(status)) return AbstractTxn.STATUS_UNRECONCILED;
        switch (status.trim().toLowerCase()) {
            case "uncleared":
            case "unreconciled":
                return AbstractTxn.STATUS_UNRECONCILED;
            case "cleared":
                return AbstractTxn.STATUS_CLEARED;
            case "reconciling":
                return AbstractTxn.STATUS_RECONCILING;
            default:
                throw new WriteException("Unknown status: " + status
                    + ". Use Uncleared, Cleared or Reconciling.");
        }
    }

    private static long money(String text, int decimalPlaces, String what) throws WriteException {
        try {
            return MoneyParser.toMinorUnits(text, decimalPlaces);
        } catch (IllegalArgumentException e) {
            throw new WriteException("Could not read " + what + ": " + e.getMessage());
        }
    }

    static String text(Map<String, Object> item, String key) {
        Object value = item.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static String trimmed(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
