package com.moneydance.modules.features.mcpserver.utils;

/**
 * The most recent reconcile recorded across a set of transactions.
 *
 * Moneydance keeps no reconcile history on the account itself. What it does keep
 * is a pair of parameters on every transaction cleared during a reconcile: the
 * date the reconcile was performed, and the statement date it was performed
 * against. Folding those over an account's transactions recovers when it was
 * last reconciled.
 */
public final class ReconciliationInfo {

    /** Date the reconcile was performed (YYYYMMDD), or 0 if the account has never been reconciled. */
    public final int reconciledDate;

    /** Statement date the reconcile was performed against (YYYYMMDD). */
    public final int statementDate;

    private ReconciliationInfo(int reconciledDate, int statementDate) {
        this.reconciledDate = reconciledDate;
        this.statementDate = statementDate;
    }

    public static ReconciliationInfo none() {
        return new ReconciliationInfo(0, 0);
    }

    public boolean exists() {
        return reconciledDate > 0;
    }

    /**
     * Folds in one transaction's stored reconcile parameters, keeping whichever
     * reconcile is the more recent.
     */
    public ReconciliationInfo including(String storedReconciledDate, String storedStatementDate) {
        int reconciled = asDate(storedReconciledDate);
        if (reconciled <= 0 || reconciled <= this.reconciledDate) return this;

        int statement = asDate(storedStatementDate);
        return new ReconciliationInfo(reconciled, statement > 0 ? statement : reconciled);
    }

    private static int asDate(String stored) {
        if (stored == null) return 0;
        String trimmed = stored.trim();
        if (trimmed.length() != 8 || !trimmed.chars().allMatch(Character::isDigit)) return 0;
        return Integer.parseInt(trimmed);
    }
}
