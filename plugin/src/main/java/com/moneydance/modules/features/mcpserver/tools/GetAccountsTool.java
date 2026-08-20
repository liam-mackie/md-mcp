package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.infinitekind.moneydance.model.*;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.AccountHelper;
import com.moneydance.modules.features.mcpserver.utils.ReconciliationInfo;

/**
 * Implementation of the 'get_accounts' tool.
 */
public class GetAccountsTool implements McpTool {

    /** Reconcile parameters Moneydance writes on a transaction; see AbstractTxn.TAG_RECON_DATE. */
    private static final String PARAM_RECONCILED_DATE = "rec_dt";
    private static final String PARAM_RECONCILED_AS_OF = "rec_asof";

    @Override
    public String getName() {
        return "get_accounts";
    }

    @Override
    public String getDescription() {
        return "Lists all accounts (bank, credit card, investment, loan, asset) with their balances, status, and metadata (ticker, account number, notes). Also returns each account's opening balance and opening date, and its cleared and reconciling balances. Supports historical dates and balance types. Use this tool to discover account IDs, types (e.g., to identify investment or credit card accounts), and details before performing scoped calculations or operations on a subset of accounts.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"as_of_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD). Defaults to today.\"}," +
                "\"cleared_only\":{\"type\":\"boolean\",\"description\":\"If true, only includes cleared transactions in the balance calculation. Defaults to false.\"}," +
                "\"include_inactive\":{\"type\":\"boolean\",\"description\":\"Whether to include inactive accounts. Defaults to true.\"}," +
                "\"include_hidden\":{\"type\":\"boolean\",\"description\":\"Whether to include hidden accounts. Defaults to true.\"}," +
                "\"include_reconciliation\":{\"type\":\"boolean\",\"description\":\"Work out when each account was last reconciled and what it was reconciled to. Off by default because it reads every transaction in the account.\"}" +
                "}," +
                "\"description\":\"Returns account details including: id, name, type, balance, balance_base, total_balance, currency, ticker, account_number, notes, is_inactive, is_hidden, start_balance, opening_date, cleared_balance, reconciling_balance, and (with include_reconciliation) last_reconciled_date, last_reconciled_statement_date, last_reconciled_balance.\"" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("Moneydance context not available");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        // Parse parameters with defaults
        String isoDate = JsonParser.getString(paramsJson, "as_of_date");
        int mdDate = isoDate != null ? DateUtil.decodeIsoDate(isoDate) : DateUtil.getToday();
        
        boolean clearedOnly = false;
        String clearedOnlyStr = JsonParser.getString(paramsJson, "cleared_only");
        if (clearedOnlyStr != null) clearedOnly = Boolean.parseBoolean(clearedOnlyStr);
        
        boolean includeInactive = true;
        String incInactiveStr = JsonParser.getString(paramsJson, "include_inactive");
        if (incInactiveStr != null) includeInactive = Boolean.parseBoolean(incInactiveStr);
        
        boolean includeHidden = true;
        String incHiddenStr = JsonParser.getString(paramsJson, "include_hidden");
        if (incHiddenStr != null) includeHidden = Boolean.parseBoolean(incHiddenStr);

        boolean includeReconciliation = false;
        String incReconStr = JsonParser.getString(paramsJson, "include_reconciliation");
        if (incReconStr != null) includeReconciliation = Boolean.parseBoolean(incReconStr);

        CurrencyType base = book.getCurrencies().getBaseType();
        JsonArrayBuilder accountsArray = new JsonArrayBuilder();
        AccountIterator it = new AccountIterator(book.getRootAccount());

        while (it.hasNext()) {
            Account acct = it.next();
            
            // Apply filters
            if (!includeInactive && acct.getAccountIsInactive()) continue;
            if (!includeHidden && acct.getHideOnHomePage()) continue;

            if (isBalanceAccount(acct)) {
                accountsArray.addObject(accountToJson(acct, book, mdDate, clearedOnly, base, includeReconciliation));
            }
        }

        return new JsonObjectBuilder()
            .putArray("content", new JsonArrayBuilder()
                .addObject(new JsonObjectBuilder()
                    .put("type", "text")
                    .put("text", accountsArray.build())))
            .put("isError", false)
            .build();
    }

    /**
     * Converts a single account to a JsonObjectBuilder with all metadata and balances.
     * Extracted for unit testing without FeatureModuleContext.
     */
    public JsonObjectBuilder accountToJson(Account acct, AccountBook book, int mdDate, boolean clearedOnly, CurrencyType base) {
        return accountToJson(acct, book, mdDate, clearedOnly, base, false);
    }

    /**
     * As above, optionally working out when the account was last reconciled.
     * That answer costs a pass over the account's transactions, so it is opt-in.
     */
    public JsonObjectBuilder accountToJson(Account acct, AccountBook book, int mdDate, boolean clearedOnly,
                                           CurrencyType base, boolean includeReconciliation) {
        long balance;
        long recursiveBalanceBase;
        
        if (mdDate != DateUtil.getToday() || clearedOnly) {
            balance = getSafeBalance(book, acct, mdDate, clearedOnly);
            recursiveBalanceBase = calculateRecursiveBalanceBase(book, acct, mdDate, clearedOnly, base);
        } else {
            balance = acct.getBalance();
            recursiveBalanceBase = calculateRecursiveBalanceBase(book, acct, DateUtil.getToday(), false, base);
        }

        long balanceBase = CurrencyUtil.convertValue(balance, acct.getCurrencyType(), base, mdDate);
        long recursiveBalance = CurrencyUtil.convertValue(recursiveBalanceBase, base, acct.getCurrencyType(), mdDate);

        JsonObjectBuilder acctObj = new JsonObjectBuilder()
            .put("id", acct.getUUID())
            .put("name", acct.getFullAccountName())
            .put("type", acct.getAccountType().name())
            .put("balance", CurrencyFormatter.toDecimal(balance, acct.getCurrencyType()))
            .put("balance_base", CurrencyFormatter.toDecimal(balanceBase, base))
            .put("total_balance", CurrencyFormatter.toDecimal(recursiveBalance, acct.getCurrencyType()))
            .put("total_balance_base", CurrencyFormatter.toDecimal(recursiveBalanceBase, base))
            .put("currency", acct.getCurrencyType().getIDString())
            .put("is_inactive", acct.getAccountIsInactive())
            .put("is_hidden", acct.getHideOnHomePage())
            .put("as_of_date", DateUtil.encodeIsoDate(mdDate))
            .put("cleared_only", clearedOnly)
            .put("start_balance", CurrencyFormatter.toDecimal(acct.getStartBalance(), acct.getCurrencyType()))
            .put("cleared_balance", CurrencyFormatter.toDecimal(acct.getClearedBalance(), acct.getCurrencyType()))
            .put("reconciling_balance", CurrencyFormatter.toDecimal(acct.getReconcilingBalance(), acct.getCurrencyType()));

        int openingDate = acct.getCreationDateInt();
        if (openingDate > 0) acctObj.put("opening_date", DateUtil.encodeIsoDate(openingDate));

        if (includeReconciliation) addReconciliationToJson(acctObj, acct, book);
        
        // --- Metadata Extraction ---
        addMetadataToJson(acctObj, acct);
        
        if (AccountUtil.getBalanceAsOfDate(book, acct, mdDate, clearedOnly) == Long.MIN_VALUE) {
            acctObj.put("data_quality", "warning: balance unavailable for this date");
        }
        
        Account parent = acct.getParentAccount();
        if (parent != null && parent.getAccountType() != Account.AccountType.ROOT) {
            acctObj.put("parent_id", parent.getUUID());
        }
        
        if (acct.getAccountType() == Account.AccountType.SECURITY) {
            acctObj.put("shares", balance);
        }
        return acctObj;
    }

    /**
     * Populates the JSON object with account metadata.
     * Separated for clarity and testing.
     */
    protected void addMetadataToJson(JsonObjectBuilder acctObj, Account acct) {
        CurrencyType curr = acct.getCurrencyType();
        if (curr != null) {
            String ticker = curr.getTickerSymbol();
            if (ticker != null && !ticker.trim().isEmpty()) {
                acctObj.put("ticker", ticker);
            }
        }

        String notes = acct.getAccountDescription();
        if (notes != null && !notes.trim().isEmpty()) {
            acctObj.put("notes", notes);
        }

        String acctNum = null;
        switch (acct.getAccountType()) {
            case BANK: acctNum = acct.getBankAccountNumber(); break;
            case INVESTMENT: acctNum = acct.getInvestAccountNumber(); break;
            case CREDIT_CARD: acctNum = acct.getCardNumber(); break;
            case LOAN:
            case ASSET:
                double rate = acct.getInterestRate();
                if (rate != 0) acctObj.put("interest_rate", rate);
                break;
        }
        if (acctNum != null && !acctNum.trim().isEmpty()) {
            acctObj.put("account_number", acctNum);
        }
    }

    /**
     * Reports when the account was last reconciled, recovered from the reconcile
     * parameters Moneydance writes onto the transactions themselves.
     */
    protected void addReconciliationToJson(JsonObjectBuilder acctObj, Account acct, AccountBook book) {
        ReconciliationInfo info = ReconciliationInfo.none();
        for (AbstractTxn txn : book.getTransactionSet().getTxnsForAccount(acct)) {
            info = info.including(txn.getParameter(PARAM_RECONCILED_DATE, null),
                                  txn.getParameter(PARAM_RECONCILED_AS_OF, null));
        }
        if (!info.exists()) return;

        acctObj.put("last_reconciled_date", DateUtil.encodeIsoDate(info.reconciledDate));
        acctObj.put("last_reconciled_statement_date", DateUtil.encodeIsoDate(info.statementDate));

        long balance = AccountUtil.getBalanceAsOfDate(book, acct, info.statementDate, true);
        if (balance != Long.MIN_VALUE) {
            acctObj.put("last_reconciled_balance", CurrencyFormatter.toDecimal(balance, acct.getCurrencyType()));
        }
    }

    private long getSafeBalance(AccountBook book, Account acct, int date, boolean clearedOnly) {
        long b = AccountUtil.getBalanceAsOfDate(book, acct, date, clearedOnly);
        return (b == Long.MIN_VALUE) ? 0 : b;
    }

    private long calculateRecursiveBalanceBase(AccountBook book, Account root, int date, boolean clearedOnly, CurrencyType base) {
        long balance = getSafeBalance(book, root, date, clearedOnly);
        long totalBase = CurrencyUtil.convertValue(balance, root.getCurrencyType(), base, date);
        
        for (int i = 0; i < root.getSubAccountCount(); i++) {
            totalBase += calculateRecursiveBalanceBase(book, root.getSubAccount(i), date, clearedOnly, base);
        }
        return totalBase;
    }


    private boolean isBalanceAccount(Account acct) {
        return acct.getAccountType() != Account.AccountType.SECURITY &&
               (com.moneydance.modules.features.mcpserver.utils.AccountHelper.isAsset(acct) ||
                com.moneydance.modules.features.mcpserver.utils.AccountHelper.isLiability(acct));
    }

}
