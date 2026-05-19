package com.moneydance.modules.features.mcpserver.tools;

import org.junit.jupiter.api.Test;
import com.infinitekind.moneydance.model.*;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import static org.junit.jupiter.api.Assertions.*;

public class GetNetWorthToolTest {

    private void injectAccount(AccountBook book, Account parent, Account child) {
        child.setParentAccount(parent);
        try {
            java.lang.reflect.Field subAccountsField = Account.class.getDeclaredField("subAccounts");
            subAccountsField.setAccessible(true);
            java.util.concurrent.CopyOnWriteArrayList<Account> list = 
                (java.util.concurrent.CopyOnWriteArrayList<Account>) subAccountsField.get(parent);
            list.add(child);
            
            java.lang.reflect.Field objectsByTypeField = null;
            for (java.lang.reflect.Field f : AccountBook.class.getDeclaredFields()) {
                if (f.getName().equals("objectsByTypeAndID")) {
                    objectsByTypeField = f;
                    break;
                }
            }
            if (objectsByTypeField != null) {
                objectsByTypeField.setAccessible(true);
                java.util.HashMap<String, java.util.HashMap<String, com.infinitekind.tiksync.SyncableItem>> map =
                    (java.util.HashMap<String, java.util.HashMap<String, com.infinitekind.tiksync.SyncableItem>>) objectsByTypeField.get(book);
                java.util.HashMap<String, com.infinitekind.tiksync.SyncableItem> acctMap = 
                    map.computeIfAbsent("acct", k -> new java.util.HashMap<>());
                acctMap.put(child.getUUID(), child);
            }
        } catch (Exception e) {
            fail("Failed to inject account: " + e.getMessage());
        }
    }

    @Test
    void testMetadata() {
        GetNetWorthTool tool = new GetNetWorthTool();
        assertEquals("get_net_worth", tool.getName());
        
        assertTrue(tool.getDescription().contains("Calculates aggregate net worth"));
        assertTrue(tool.getDescription().contains("limitations"));
        
        String schema = tool.getInputSchema();
        assertTrue(schema.contains("as_of_date"));
        assertTrue(schema.contains("balance_type"));
        assertTrue(schema.contains("ignore_net_worth_flags"));
        assertTrue(schema.contains("exclude_children_of_excluded_parents"));
        assertFalse(schema.contains("account_ids"));
    }

    private void setBalance(Account acct, long balance) {
        try {
            java.lang.reflect.Field balancesField = Account.class.getDeclaredField("balances");
            balancesField.setAccessible(true);
            
            com.infinitekind.moneydance.model.Balances balancesObj = new com.infinitekind.moneydance.model.Balances();
            
            java.lang.reflect.Field balField = com.infinitekind.moneydance.model.Balances.class.getDeclaredField("balance");
            balField.setAccessible(true);
            balField.set(balancesObj, balance);
            
            java.lang.reflect.Field curBalField = com.infinitekind.moneydance.model.Balances.class.getDeclaredField("currentBalance");
            curBalField.setAccessible(true);
            curBalField.set(balancesObj, balance);
            
            balancesField.set(acct, balancesObj);
        } catch (Exception e) {
            System.err.println("Could not set balance via reflection on Balances: " + e.getMessage());
        }
    }

    private CurrencyType setupUSD(AccountBook book) {
        CurrencyType usdRef = null;
        try {
            java.lang.reflect.Field currenciesField = null;
            for (java.lang.reflect.Field f : AccountBook.class.getDeclaredFields()) {
                if (f.getType().equals(CurrencyTable.class)) {
                    currenciesField = f;
                    break;
                }
            }
            if (currenciesField != null) {
                currenciesField.setAccessible(true);
                CurrencyTable table = new CurrencyTable(book);
                currenciesField.set(book, table);
                
                CurrencyType usd = new CurrencyType(table);
                usd.setName("USD");
                usd.setIdString("USD");
                usd.setRawRate(1.0, false);
                usd.setUserRate(1.0);
                usd.setDecimalPlaces(2);
                table.setBaseType(usd);
                usdRef = usd;
            }
        } catch (Exception e) {
            fail("Failed to setup currencies: " + e.getMessage());
        }
        return usdRef;
    }

    @Test
    void testExecuteRespectsIncludeInNetWorth() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        CurrencyType usdRef = setupUSD(book);

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        root.setCurrencyType(usdRef);
        book.setRootAccount(root);

        Account bank1 = new Account(book);
        bank1.setAccountType(Account.AccountType.BANK);
        bank1.setAccountName("Checking");
        bank1.setCurrencyType(usdRef);
        setBalance(bank1, 100000); // $1000.00
        injectAccount(book, root, bank1);

        Account bank2 = new Account(book);
        bank2.setAccountType(Account.AccountType.BANK);
        bank2.setAccountName("Excluded Checking");
        bank2.setCurrencyType(usdRef);
        setBalance(bank2, 200000); // $2000.00
        bank2.setIncludeInNetWorth(false); // EXCLUDED FROM NET WORTH!
        injectAccount(book, root, bank2);

        FeatureModuleContext mockContext = (FeatureModuleContext) java.lang.reflect.Proxy.newProxyInstance(
            FeatureModuleContext.class.getClassLoader(),
            new Class<?>[] { FeatureModuleContext.class },
            new java.lang.reflect.InvocationHandler() {
                @Override
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
                    if (method.getName().equals("getCurrentAccountBook")) return book;
                    if (method.getName().equals("getRootAccount")) return root;
                    return null;
                }
            }
        );

        GetNetWorthTool tool = new GetNetWorthTool();
        
        // Default execution (ignore_net_worth_flags = false)
        String response = tool.execute("{}", mockContext);
        assertNotNull(response);
        assertTrue(response.contains("\\\"net_worth\\\":\\\"1000.00\\\""), 
            "Should only include bank1. Response: " + response);
    }

    @Test
    void testExecuteRespectsIgnoreNetWorthFlags() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        CurrencyType usdRef = setupUSD(book);

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        root.setCurrencyType(usdRef);
        book.setRootAccount(root);

        Account bank1 = new Account(book);
        bank1.setAccountType(Account.AccountType.BANK);
        bank1.setAccountName("Checking");
        bank1.setCurrencyType(usdRef);
        setBalance(bank1, 100000); // $1000.00
        injectAccount(book, root, bank1);

        Account bank2 = new Account(book);
        bank2.setAccountType(Account.AccountType.BANK);
        bank2.setAccountName("Excluded Checking");
        bank2.setCurrencyType(usdRef);
        setBalance(bank2, 200000); // $2000.00
        bank2.setIncludeInNetWorth(false); // EXCLUDED FROM NET WORTH!
        injectAccount(book, root, bank2);

        FeatureModuleContext mockContext = (FeatureModuleContext) java.lang.reflect.Proxy.newProxyInstance(
            FeatureModuleContext.class.getClassLoader(),
            new Class<?>[] { FeatureModuleContext.class },
            new java.lang.reflect.InvocationHandler() {
                @Override
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
                    if (method.getName().equals("getCurrentAccountBook")) return book;
                    if (method.getName().equals("getRootAccount")) return root;
                    return null;
                }
            }
        );

        GetNetWorthTool tool = new GetNetWorthTool();

        // With ignore_net_worth_flags = true
        String responseFlags = tool.execute("{\"ignore_net_worth_flags\":true}", mockContext);
        assertNotNull(responseFlags);
        assertTrue(responseFlags.contains("\\\"net_worth\\\":\\\"3000.00\\\""), 
            "Should include both accounts when flags are ignored. Response: " + responseFlags);
    }

    @Test
    void testExecuteExcludesChildrenOfExcludedParents() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        CurrencyType usdRef = setupUSD(book);

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        root.setCurrencyType(usdRef);
        book.setRootAccount(root);

        Account parent = new Account(book);
        parent.setAccountType(Account.AccountType.BANK);
        parent.setAccountName("Excluded Parent");
        parent.setCurrencyType(usdRef);
        parent.setIncludeInNetWorth(false); // Excluded!
        setBalance(parent, 0);
        injectAccount(book, root, parent);

        Account child = new Account(book);
        child.setAccountType(Account.AccountType.BANK);
        child.setAccountName("Included Child");
        child.setCurrencyType(usdRef);
        child.setIncludeInNetWorth(true); // Included!
        setBalance(child, 150000); // $1500.00
        injectAccount(book, parent, child);

        FeatureModuleContext mockContext = (FeatureModuleContext) java.lang.reflect.Proxy.newProxyInstance(
            FeatureModuleContext.class.getClassLoader(),
            new Class<?>[] { FeatureModuleContext.class },
            new java.lang.reflect.InvocationHandler() {
                @Override
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
                    if (method.getName().equals("getCurrentAccountBook")) return book;
                    if (method.getName().equals("getRootAccount")) return root;
                    return null;
                }
            }
        );

        GetNetWorthTool tool = new GetNetWorthTool();
        String response = tool.execute("{}", mockContext);
        
        assertNotNull(response);
        assertTrue(response.contains("\\\"net_worth\\\":\\\"0.00\\\""), 
            "Should exclude child of excluded parent. Response: " + response);
    }
}
