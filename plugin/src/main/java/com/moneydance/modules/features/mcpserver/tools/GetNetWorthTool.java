package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.McpLogger;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.AccountUtil;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;

/**
 * Implementation of the 'get_net_worth' tool.
 */
public class GetNetWorthTool implements McpTool {

    @Override
    public String getName() {
        return "get_net_worth";
    }

    @Override
    public String getDescription() {
        return "Calculates aggregate net worth, assets, and liabilities. WARNING: If the query is restricted to a specific type (e.g., 'investment accounts' or 'liquid net worth'), you MUST call 'get_accounts' first to discover target IDs/types, filter them, and supply them in 'account_ids'. Never query 'get_net_worth' without 'account_ids' if the scope is restricted.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"as_of_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD)\"}," +
                "\"account_ids\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},\"description\":\"Optional list of account UUIDs. If you only want the net worth of a specific subset (e.g. investment accounts), you must first discover target UUIDs using 'get_accounts' and supply them here.\"}" +
                "}" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("No Moneydance context");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        String isoDate = JsonParser.getString(paramsJson, "as_of_date");
        int mdDate = isoDate != null ? DateUtil.decodeIsoDate(isoDate) : 0;
        
        boolean isFiltered = false;
        Set<String> targetIds = new HashSet<>();
        Object parsedParams = JsonParser.parse(paramsJson);
        if (parsedParams instanceof Map) {
            Map<?, ?> paramsMap = (Map<?, ?>) parsedParams;
            Object idsVal = paramsMap.get("account_ids");
            if (idsVal == null) {
                idsVal = paramsMap.get("account_id");
            }
            if (idsVal != null) {
                isFiltered = true;
                if (idsVal instanceof List) {
                    for (Object item : (List<?>) idsVal) {
                        String cleaned = cleanUuid(String.valueOf(item));
                        if (cleaned != null && !cleaned.isEmpty()) {
                            targetIds.add(cleaned);
                        }
                    }
                } else {
                    String cleaned = cleanUuid(String.valueOf(idsVal));
                    if (cleaned != null && !cleaned.isEmpty()) {
                        targetIds.add(cleaned);
                    }
                }
            }
        }

        Set<String> expandedTargetIds = null;
        if (isFiltered) {
            expandedTargetIds = new HashSet<>();
            for (String id : targetIds) {
                Account targetAcct = findAccountByUUID(book.getRootAccount(), id);
                if (targetAcct != null) {
                    expandedTargetIds.addAll(com.moneydance.modules.features.mcpserver.utils.AccountHelper.getAccountAndDescendants(targetAcct));
                } else {
                    McpLogger.log("Warning: Account ID not found in book: " + id);
                }
            }
        }

        com.infinitekind.moneydance.model.CurrencyType base = book.getCurrencies().getBaseType();
        long totalAssets = 0;
        long totalLiabilities = 0;

        // Traverse using AccountIterator
        int conversionDate = mdDate > 0 ? mdDate : DateUtil.getToday();
        com.infinitekind.moneydance.model.AccountIterator it = 
            new com.infinitekind.moneydance.model.AccountIterator(book.getRootAccount());
        
        while (it.hasNext()) {
            Account acct = it.next();
            McpLogger.log("Calculating balance for: " + acct.getFullAccountName());
            
            // Skip if we have a target list and this account isn't in it
            if (isFiltered && !expandedTargetIds.contains(acct.getUUID())) {
                continue;
            }

            // Filter using standard SDK-aligned logic
            if (com.moneydance.modules.features.mcpserver.utils.AccountHelper.shouldIncludeInNetWorth(acct)) {
                long balance = (mdDate > 0) ? 
                    com.infinitekind.moneydance.model.AccountUtil.getBalanceAsOfDate(book, acct, mdDate) : 
                    acct.getBalance();
                
                // Sanitize sentinel error values from SDK
                if (balance == Long.MIN_VALUE) {
                    McpLogger.log("Warning: Skipping " + acct.getFullAccountName() + " because balance is unavailable for " + (mdDate > 0 ? mdDate : "current date"));
                    balance = 0;
                }
                
                com.infinitekind.moneydance.model.CurrencyType acctCurrency = acct.getCurrencyType();
                if (acctCurrency != null) {
                    long valueInBase;
                    if (acctCurrency.getIDString().equals(base.getIDString())) {
                        valueInBase = balance;
                    } else {
                        valueInBase = com.infinitekind.moneydance.model.CurrencyUtil.convertValue(
                            balance, acctCurrency, base, conversionDate);
                    }
                    
                    if (com.moneydance.modules.features.mcpserver.utils.AccountHelper.isAsset(acct)) {
                        totalAssets += valueInBase;
                    } else if (com.moneydance.modules.features.mcpserver.utils.AccountHelper.isLiability(acct)) {
                        totalLiabilities += valueInBase;
                    }
                }
            }
        }

        String resultJson = new JsonObjectBuilder()
            .put("date", mdDate > 0 ? DateUtil.encodeIsoDate(mdDate) : "current")
            .put("total_assets", CurrencyFormatter.toDecimal(totalAssets, base))
            .put("total_liabilities", CurrencyFormatter.toDecimal(totalLiabilities, base))
            .put("net_worth", CurrencyFormatter.toDecimal(totalAssets + totalLiabilities, base))
            .put("currency", base.getIDString())
            .build();

        return new JsonObjectBuilder()
            .putArray("content", new JsonArrayBuilder()
                .addObject(new JsonObjectBuilder()
                    .put("type", "text")
                    .put("text", resultJson)))
            .put("isError", false)
            .build();
    }


    private String cleanUuid(String uuid) {
        if (uuid == null) return null;
        uuid = uuid.trim();
        if (uuid.startsWith("\"") && uuid.endsWith("\"") && uuid.length() > 1) {
            uuid = uuid.substring(1, uuid.length() - 1);
        }
        if (uuid.startsWith("'") && uuid.endsWith("'") && uuid.length() > 1) {
            uuid = uuid.substring(1, uuid.length() - 1);
        }
        return uuid.trim();
    }

    private Account findAccountByUUID(Account root, String uuid) {
        if (root == null || uuid == null) return null;
        if (uuid.equals(root.getUUID())) return root;
        com.infinitekind.moneydance.model.AccountIterator it = 
            new com.infinitekind.moneydance.model.AccountIterator(root);
        while (it.hasNext()) {
            Account acct = it.next();
            if (uuid.equals(acct.getUUID())) {
                return acct;
            }
        }
        return null;
    }

}
