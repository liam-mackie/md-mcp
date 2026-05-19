package com.moneydance.modules.features.mcpserver.tools;

import org.junit.jupiter.api.Test;
import com.infinitekind.moneydance.model.*;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import java.util.List;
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
        
        // Refined description assertions for scoped net worth queries
        assertTrue(tool.getDescription().contains("Calculates aggregate net worth"));
        assertTrue(tool.getDescription().contains("WARNING: If the query is restricted to a specific type"));
        
        // Refined schema parameter assertions
        String schema = tool.getInputSchema();
        assertTrue(schema.contains("Optional list of account UUIDs. If you only want the net worth of a specific subset"));
    }

    @Test
    void testParameterExtraction() {
        String params = "{\"as_of_date\":\"2024-01-01\", \"account_ids\":[\"acct1\", \"acct2\"]}";
        assertEquals("2024-01-01", JsonParser.getString(params, "as_of_date"));
        assertEquals("[\"acct1\",\"acct2\"]", JsonParser.getValue(params, "account_ids"));
    }

    @Test
    void testJsonArrayParsing() {
        // Test that the tool can handle various JSON array formats
        String params = "{\"account_ids\": [\"uuid-1\", \"uuid-2\"]}";
        String idsValue = JsonParser.getValue(params, "account_ids");
        Object parsed = JsonParser.parse(idsValue);
        
        assertTrue(parsed instanceof List);
        List<?> list = (List<?>) parsed;
        assertEquals(2, list.size());
        assertEquals("uuid-1", list.get(0));
        assertEquals("uuid-2", list.get(1));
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

    @Test
    void testExecuteRespectsIncludeInNetWorth() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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
        String response = tool.execute("{}", mockContext);
        
        System.err.println("DEBUG Bank1 balance: " + bank1.getBalance());
        System.err.println("DEBUG Bank1 start balance: " + bank1.getStartBalance());
        System.err.println("DEBUG Bank1 cur ID: " + bank1.getCurrencyType().getIDString());
        System.err.println("DEBUG Base cur ID: " + book.getCurrencies().getBaseType().getIDString());

        assertNotNull(response);
        // Excluded Checking must not be added to net worth, so assets must be 1000.0.
        assertTrue(response.contains("1000.0"), 
            "Should only include bank1 in assets. Response: " + response);
    }

    @Test
    void testExecuteWithInvestmentAccountRecursivelyExpands() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        root.setCurrencyType(usdRef);
        book.setRootAccount(root);

        Account investment = new Account(book);
        investment.setAccountType(Account.AccountType.INVESTMENT);
        investment.setAccountName("My Portfolio");
        investment.setCurrencyType(usdRef);
        setBalance(investment, 0);
        injectAccount(book, root, investment);

        Account security = new Account(book);
        security.setAccountType(Account.AccountType.SECURITY);
        security.setAccountName("AAPL Holding");
        security.setCurrencyType(usdRef);
        setBalance(security, 500000); // $5000.00 value
        injectAccount(book, investment, security);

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
        // Request ONLY the investment account's UUID.
        String params = "{\"account_ids\":[\"" + investment.getUUID() + "\"]}";
        String response = tool.execute(params, mockContext);
        
        assertNotNull(response);
        // The child security account AAPL ($5000.00) must be recursively included in net worth!
        assertTrue(response.contains("5000.0"), 
            "Should recursively expand investment account to include security holding. Response: " + response);
    }

    @Test
    void testExecuteWithInvalidAccountIdDoesNotFallback() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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
        // Request a non-existent UUID.
        String params = "{\"account_ids\":[\"non-existent-uuid\"]}";
        String response = tool.execute(params, mockContext);
        
        assertNotNull(response);
        // It must NOT fallback to calculating checking ($1000.00), so response must contain 0.0, NOT 1000.0.
        assertTrue(response.contains("0.0"), 
            "Should return 0.0 net worth for non-existent account ID. Response: " + response);
        assertFalse(response.contains("1000.0"), 
            "Should not fallback to including all accounts. Response: " + response);
    }

    @Test
    void testExecuteWithSingularStringAccountId() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        root.setCurrencyType(usdRef);
        book.setRootAccount(root);

        Account bank1 = new Account(book);
        bank1.setAccountType(Account.AccountType.BANK);
        bank1.setAccountName("Checking1");
        bank1.setCurrencyType(usdRef);
        setBalance(bank1, 100000); // $1000.00
        injectAccount(book, root, bank1);

        Account bank2 = new Account(book);
        bank2.setAccountType(Account.AccountType.BANK);
        bank2.setAccountName("Checking2");
        bank2.setCurrencyType(usdRef);
        setBalance(bank2, 200000); // $2000.00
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
        // Request bank1 as a singular string instead of an array.
        String params = "{\"account_ids\":\"" + bank1.getUUID() + "\"}";
        String response = tool.execute(params, mockContext);
        
        assertNotNull(response);
        // It must correctly parse and return bank1 ($1000.00), NOT bank2 ($2000.00) or total ($3000.00).
        assertTrue(response.contains("1000.0"), 
            "Should include checking1. Response: " + response);
        assertFalse(response.contains("3000.0"), 
            "Should not fallback to total of all accounts. Response: " + response);
    }

    @Test
    void testExecuteExcludesChildrenOfExcludedParents() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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
        // Under NetWorthCalculator, the child of an excluded parent should be excluded by default.
        // Therefore, Net Worth should be 0.0, not 1500.0.
        assertTrue(response.contains("0.0"), 
            "Should exclude child of excluded parent. Response: " + response);
        assertFalse(response.contains("1500.0"), 
            "Should not include child balance when parent is excluded. Response: " + response);
    }
}
