package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.McpLogger;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.Map;

/**
 * Implementation of the 'get_net_worth' tool.
 * Computes aggregate net worth strictly using Moneydance's internal NetWorthCalculator.
 * Note: Individual assets/liabilities breakdowns and specific account filtering are not
 * supported due to limitations in the desktop Moneydance SDK class.
 */
public class GetNetWorthTool implements McpTool {

    @Override
    public String getName() {
        return "get_net_worth";
    }

    @Override
    public String getDescription() {
        return "Calculates aggregate net worth using Moneydance's internal calculation engine. " +
               "Returns the single overall net worth total as of a given date (and optional filters for flags or balance types) " +
               "in the book's base currency. Note: Individual assets/liabilities breakdowns and specific account filtering " +
               "are not supported due to Moneydance core engine limitations.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"as_of_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD) to calculate net worth as of. Defaults to current date.\"}," +
                "\"balance_type\":{\"type\":\"string\",\"enum\":[\"current\",\"normal\"],\"description\":\"Whether to use 'current' balance (default) or 'normal' (to include future-dated transactions).\"}," +
                "\"ignore_net_worth_flags\":{\"type\":\"boolean\",\"description\":\"If true, includes all asset/liability accounts, ignoring the 'Include in Net Worth' flag. Defaults to false.\"}," +
                "\"exclude_children_of_excluded_parents\":{\"type\":\"boolean\",\"description\":\"If true, recursively excludes sub-accounts of excluded parents. Defaults to true.\"}" +
                "}" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("No Moneydance context");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        String isoDate = null;
        String balanceTypeStr = "current";
        boolean ignoreNetWorthFlags = false;
        boolean excludeChildren = true;

        Object parsedParams = JsonParser.parse(paramsJson);
        if (parsedParams instanceof Map) {
            Map<?, ?> paramsMap = (Map<?, ?>) parsedParams;
            
            Object dateVal = paramsMap.get("as_of_date");
            if (dateVal != null) {
                isoDate = String.valueOf(dateVal);
            }
            
            Object typeVal = paramsMap.get("balance_type");
            if (typeVal != null) {
                balanceTypeStr = String.valueOf(typeVal);
            }
            
            Object ignoreFlagsVal = paramsMap.get("ignore_net_worth_flags");
            if (ignoreFlagsVal instanceof Boolean) {
                ignoreNetWorthFlags = (Boolean) ignoreFlagsVal;
            } else if (ignoreFlagsVal != null) {
                ignoreNetWorthFlags = Boolean.parseBoolean(String.valueOf(ignoreFlagsVal));
            }
            
            Object excludeChildrenVal = paramsMap.get("exclude_children_of_excluded_parents");
            if (excludeChildrenVal instanceof Boolean) {
                excludeChildren = (Boolean) excludeChildrenVal;
            } else if (excludeChildrenVal != null) {
                excludeChildren = Boolean.parseBoolean(String.valueOf(excludeChildrenVal));
            }
        }

        int mdDate = isoDate != null ? DateUtil.decodeIsoDate(isoDate) : 0;
        com.infinitekind.moneydance.model.CurrencyType base = book.getCurrencies().getBaseType();

        com.infinitekind.moneydance.model.NetWorthCalculator calc = 
            new com.infinitekind.moneydance.model.NetWorthCalculator(book, base);
        
        // Apply parameters
        if (mdDate > 0) {
            calc.setAsOfDate(mdDate);
        }

        if ("normal".equalsIgnoreCase(balanceTypeStr)) {
            calc.setBalanceType(Account.BalanceType.NORMAL);
        } else {
            calc.setBalanceType(Account.BalanceType.CURRENT);
        }

        calc.setIgnoreAccountSpecificNetWorthFlags(ignoreNetWorthFlags);
        calc.setExcludeChildrenOfExcludedParents(excludeChildren);

        // Perform calculation
        com.infinitekind.moneydance.model.TotalAmount result = calc.calculateTotal();
        long totalVal = result != null ? result.convertToCurrency(base).getAmount() : 0L;

        double netWorthDec = CurrencyFormatter.toDecimal(totalVal, base);
        int decPlaces = base.getDecimalPlaces();
        String netWorthStr = String.format(java.util.Locale.US, "%." + decPlaces + "f", netWorthDec);

        String resultJson = new JsonObjectBuilder()
            .put("date", mdDate > 0 ? DateUtil.encodeIsoDate(mdDate) : "current")
            .put("net_worth", netWorthStr)
            .put("currency", base.getIDString())
            .put("balance_type", "normal".equalsIgnoreCase(balanceTypeStr) ? "normal" : "current")
            .put("ignore_net_worth_flags", ignoreNetWorthFlags)
            .put("exclude_children_of_excluded_parents", excludeChildren)
            .build();

        return new JsonObjectBuilder()
            .putArray("content", new JsonArrayBuilder()
                .addObject(new JsonObjectBuilder()
                    .put("type", "text")
                    .put("text", resultJson)))
            .put("isError", false)
            .build();
    }

}
