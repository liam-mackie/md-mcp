package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.ParentTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Works out a batch of new transactions.
 *
 * Every item is checked before any of them is written, so a batch either goes in
 * whole or not at all — a half-written register being the thing a backfill can
 * least afford. Items whose external_id is already in the book are reported as
 * skipped rather than failed, so re-running an interrupted backfill converges
 * instead of doubling it.
 */
final class TransactionCreatePlanner {

    private TransactionCreatePlanner() {
    }

    static WritePlan plan(AccountBook book, List<Map<String, Object>> items, String defaultAccountId)
            throws WriteException {
        if (items == null || items.isEmpty()) {
            throw new WriteException("No transactions given.");
        }

        List<String> problems = new ArrayList<>();
        List<TransactionRequest> toCreate = new ArrayList<>();
        List<Account> accounts = new ArrayList<>();
        List<Integer> createIndexes = new ArrayList<>();

        Map<Integer, JsonObjectBuilder> skips = new HashMap<>();
        Map<Integer, String> skipReasons = new HashMap<>();
        Map<Integer, String> skipExistingIds = new HashMap<>();

        JsonArrayBuilder changes = new JsonArrayBuilder();
        Map<String, Map<String, String>> existingIdsByAccount = new HashMap<>();
        Set<String> seenInBatch = new HashSet<>();

        for (int index = 0; index < items.size(); index++) {
            Map<String, Object> item = items.get(index);
            try {
                String accountId = TransactionRequest.text(item, "account_id");
                if (accountId == null || accountId.trim().isEmpty()) accountId = defaultAccountId;
                if (accountId == null || accountId.trim().isEmpty()) {
                    throw new WriteException("Missing required parameter: account_id");
                }

                Account account = TransactionBuilder.requireAccount(book, accountId.trim(), "account");
                TransactionRequest request = TransactionRequest.parse(item,
                    TransactionBuilder.decimalPlacesOf(account), account.getUUID());

                for (TransactionRequest.SplitRequest split : request.splits) {
                    TransactionBuilder.requireAccount(book, split.categoryId, "category or account");
                }

                if (request.externalId != null) {
                    String key = account.getUUID() + "|" + request.externalId;
                    if (!seenInBatch.add(key)) {
                        throw new WriteException("external_id " + request.externalId
                            + " is used more than once in this batch");
                    }
                    Map<String, String> existing = existingIdsByAccount.computeIfAbsent(account.getUUID(),
                        id -> TransactionBuilder.externalIdsIn(book, account));
                    String existingTxnId = existing.get(request.externalId);
                    if (existingTxnId != null) {
                        skips.put(index, new JsonObjectBuilder()
                            .put("action", "skip")
                            .put("account", account.getFullAccountName())
                            .put("payee", request.payee)
                            .put("external_id", request.externalId)
                            .put("existing_transaction_id", existingTxnId)
                            .put("reason", "a transaction with this external_id is already in this account"));
                        skipReasons.put(index, "a transaction with this external_id is already in this account");
                        skipExistingIds.put(index, existingTxnId);
                        continue;
                    }
                }

                toCreate.add(request);
                accounts.add(account);
                createIndexes.add(index);
            } catch (WriteException e) {
                problems.add("item " + index + ": " + e.getMessage());
            }
        }

        if (!problems.isEmpty()) {
            throw new WriteException("Nothing was written. " + problems.size() + " of " + items.size()
                + " transactions could not be accepted:\n- " + String.join("\n- ", capped(problems)));
        }

        // Changes are rendered in the caller's order so the preview reads like the batch.
        int created = 0;
        for (int index = 0; index < items.size(); index++) {
            if (skips.containsKey(index)) {
                changes.addObject(skips.get(index));
            } else {
                changes.addObject(TransactionBuilder.describeCreate(book,
                    toCreate.get(created), accounts.get(created)));
                created++;
            }
        }

        String summary = "Create " + toCreate.size() + " transaction" + (toCreate.size() == 1 ? "" : "s")
            + (skips.isEmpty() ? "" : ", skipping " + skips.size() + " already recorded");

        return new WritePlan(summary, changes, false, progress -> {
            List<ParentTxn> createdTxns = TransactionBuilder.createAll(book, toCreate, accounts);
            progress.mark();

            JsonArrayBuilder results = new JsonArrayBuilder();
            int next = 0;
            for (int index = 0; index < items.size(); index++) {
                if (skips.containsKey(index)) {
                    results.addObject(new JsonObjectBuilder()
                        .put("index", index)
                        .put("status", "skipped")
                        .put("reason", skipReasons.get(index))
                        .put("id", skipExistingIds.get(index)));
                } else {
                    results.addObject(new JsonObjectBuilder()
                        .put("index", index)
                        .put("status", "created")
                        .put("id", createdTxns.get(next).getUUID()));
                    next++;
                }
            }

            return new JsonObjectBuilder()
                .putArray("results", results)
                .put("created_count", createdTxns.size())
                .put("skipped_count", skips.size());
        });
    }

    private static List<String> capped(List<String> problems) {
        int max = 20;
        if (problems.size() <= max) return problems;
        List<String> capped = new ArrayList<>(problems.subList(0, max));
        capped.add("... and " + (problems.size() - max) + " more");
        return capped;
    }
}
