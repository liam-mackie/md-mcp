package com.moneydance.modules.features.mcpserver.tools;

import org.junit.jupiter.api.Test;
import com.infinitekind.moneydance.model.*;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import static org.junit.jupiter.api.Assertions.*;

import com.moneydance.apps.md.controller.FeatureModuleContext;

public class GetAccountsToolTest {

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
    void testGetAccountsExecution() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book, "Fake AccountBook should not be null");
        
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
                table.setBaseType(usd);
            }

            java.lang.reflect.Field txSetField = null;
            for (java.lang.reflect.Field f : AccountBook.class.getDeclaredFields()) {
                if (f.getType().equals(TransactionSet.class)) {
                    txSetField = f;
                    break;
                }
            }
            if (txSetField != null) {
                txSetField.setAccessible(true);
                TransactionSet txSet = new TransactionSet(book);
                txSetField.set(book, txSet);
            }
        } catch (Exception e) {
            e.printStackTrace();
            fail("Failed to inject currencies or transactionSet via reflection: " + e.getMessage(), e);
        }

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        book.setRootAccount(root);

        // Create some sub-accounts to test
        Account bank = new Account(book);
        bank.setAccountType(Account.AccountType.BANK);
        bank.setAccountName("Test Bank");
        injectAccount(book, root, bank);

        GetAccountsTool tool = new GetAccountsTool();
        CurrencyType base = book.getCurrencies().getBaseType();
        
        // Test single account JSON formatting
        JsonObjectBuilder obj = tool.accountToJson(bank, book, DateUtil.getToday(), false, base);
        assertNotNull(obj);
        String json = obj.build();
        assertTrue(json.contains("Test Bank"), "JSON should contain Test Bank name");
        assertTrue(json.contains("BANK"), "JSON should contain BANK account type");
    }

    @Test
    void testGetAccountsBatchExecute() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book, "Fake AccountBook should not be null");
        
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
                table.setBaseType(usd);
            }

            java.lang.reflect.Field txSetField = null;
            for (java.lang.reflect.Field f : AccountBook.class.getDeclaredFields()) {
                if (f.getType().equals(TransactionSet.class)) {
                    txSetField = f;
                    break;
                }
            }
            if (txSetField != null) {
                txSetField.setAccessible(true);
                TransactionSet txSet = new TransactionSet(book);
                txSetField.set(book, txSet);
            }
        } catch (Exception e) {
            e.printStackTrace();
            fail("Failed to inject currencies or transactionSet via reflection: " + e.getMessage(), e);
        }

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        book.setRootAccount(root);

        Account bank = new Account(book);
        bank.setAccountType(Account.AccountType.BANK);
        bank.setAccountName("Batch Bank");
        injectAccount(book, root, bank);

        FeatureModuleContext mockContext = (FeatureModuleContext) java.lang.reflect.Proxy.newProxyInstance(
            FeatureModuleContext.class.getClassLoader(),
            new Class<?>[] { FeatureModuleContext.class },
            new java.lang.reflect.InvocationHandler() {
                @Override
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
                    if (method.getName().equals("getCurrentAccountBook")) {
                        return book;
                    }
                    if (method.getName().equals("getRootAccount")) {
                        return root;
                    }
                    if (method.getName().equals("getVersion")) {
                        return "1.0";
                    }
                    if (method.getName().equals("getBuild")) {
                        return 1;
                    }
                    return null;
                }
            }
        );

        GetAccountsTool tool = new GetAccountsTool();
        String response = tool.execute("{}", mockContext);
        assertNotNull(response);
        assertTrue(response.contains("Batch Bank"), "Response should contain Batch Bank name");
    }

    @Test
    void testSecurityAccountIsExcluded() {
        AccountBook book = AccountBook.nullAccountBook();
        assertNotNull(book);
        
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
                table.setBaseType(usd);
            }

            java.lang.reflect.Field txSetField = null;
            for (java.lang.reflect.Field f : AccountBook.class.getDeclaredFields()) {
                if (f.getType().equals(TransactionSet.class)) {
                    txSetField = f;
                    break;
                }
            }
            if (txSetField != null) {
                txSetField.setAccessible(true);
                TransactionSet txSet = new TransactionSet(book);
                txSetField.set(book, txSet);
            }
        } catch (Exception e) {
            fail("Failed to setup mock book: " + e.getMessage());
        }

        Account root = new Account(book);
        root.setAccountType(Account.AccountType.ROOT);
        book.setRootAccount(root);

        Account bank = new Account(book);
        bank.setAccountType(Account.AccountType.BANK);
        bank.setAccountName("Checking Account");
        injectAccount(book, root, bank);

        Account investment = new Account(book);
        investment.setAccountType(Account.AccountType.INVESTMENT);
        investment.setAccountName("Investment Account");
        injectAccount(book, root, investment);

        Account security = new Account(book);
        security.setAccountType(Account.AccountType.SECURITY);
        security.setAccountName("Apple Stock Holding");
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

        GetAccountsTool tool = new GetAccountsTool();
        
        System.out.println("=== ITERATING ROOT DESCENDANTS IN TEST ===");
        AccountIterator testIt = new AccountIterator(root);
        while (testIt.hasNext()) {
            Account a = testIt.next();
            System.out.println("Test iterator visited: " + a.getFullAccountName() + " (type=" + a.getAccountType() + ")");
        }
        System.out.println("==========================================");

        String response = tool.execute("{}", mockContext);
        System.out.println("RESPONSE: " + response);
        
        assertNotNull(response);
        assertTrue(response.contains("Checking Account"), "Response must contain checking account");
        assertFalse(response.contains("Investment Account:USD"), "Response must NOT contain security holding");
    }
}


