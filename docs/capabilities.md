# Capabilities & Integration Guide

The Moneydance MCP Server exposes your financial data through three primary building blocks: **Tools**, **Resources**, and **Infrastructure**.

## 1. Tools (Executable Actions)

Tools are active functions that the AI Agent can invoke to query specific data points or perform analysis.

### Core Finance
| Tool | Description | Key Fields / Metadata |
| :--- | :--- | :--- |
| `get_net_worth` | Calculates aggregate net worth using Moneydance's internal calculation engine. Returns the single overall net worth total in the base currency. | `as_of_date`, `balance_type`, `ignore_net_worth_flags`, `exclude_children_of_excluded_parents` |
| `get_accounts` | Lists all accounts with balances and **institutional metadata**: ticker symbols, bank account numbers, interest rates (for loans/assets), and notes. Also returns opening balance and date, cleared and reconciling balances, and (on request) when the account was last reconciled. | `as_of_date`, `cleared_only`, `include_inactive`, `include_hidden`, `include_reconciliation` |
| `get_categories` | Lists all income and expense categories. | None |
| `get_transactions` | Search the ledger for specific activity with **audit-grade data**: multi-split breakdowns, user-defined tags, clearing status (Uncleared, Reconciling, Cleared), reconcile date, entry timestamp, and provenance (`source`, `fitid`). Results are paged and always report `total_count`. | `start_date`, `end_date`, `payee_match`, `category_id`, `account_id`, `limit`, `offset` |

### Scheduled Payments
| Tool | Description | Key Parameters |
| :--- | :--- | :--- |
| `get_reminders` | Lists every scheduled reminder, including ones that have never fired or are scheduled in the future. Returns the **full recurrence rule** (structured, plus the raw stored values), next due date, last committed date, auto-commit settings, and the transaction template with its splits. | `as_of_date`, `account_id`, `include_notes`, `include_ended`, `limit`, `offset` |
| `get_reminders_projection` | Projects what the reminders **will** post over a date window without committing anything, with totals per account. Answers "is a payment going to bounce". | `start_date`, `end_date`, `account_id`, `include_notes`, `include_committed` |

### Investments & Performance
| Tool | Description | Key Parameters |
| :--- | :--- | :--- |
| `get_investments` | Lists all held securities with shares, current value, and **ticker symbols**. | None |
| `get_security_prices` | Returns historical price snapshots for a security. | `ticker`, `start_date`, `end_date` |
| `get_security_performance` | Provides deep-dive ROI and gain/loss using **native SDK calculations** for bit-for-bit accurate cost basis, unrealized gain/loss, and annualized ROI. | `ticker`, `account_id` |
| `get_currencies` | Current exchange rates relative to base currency. | None |

### Making Changes
Every tool below previews by default and changes nothing until you pass `dry_run: false`. They all refuse to run
until writing is unlocked in the Moneydance dashboard. See **Section 5** for the full safety model.

| Tool | Description | Key Parameters |
| :--- | :--- | :--- |
| `create_transaction` | Records one transaction. | `account_id`, `date`, `payee`, `amount`, `category_id` or `splits`, `external_id` |
| `create_transactions` | Records many at once, as **one undoable action**. Either every item goes in or none does; items whose `external_id` is already present are skipped, so an interrupted backfill is safe to re-run. | `items`, `account_id` |
| `update_transaction` | Changes fields on an existing transaction, leaving the rest alone. | `id`, plus any field to change |
| `delete_transaction` | Removes a transaction. Always needs a confirmation token. | `id` |
| `set_transaction_status` | Marks transactions Uncleared, Cleared or Reconciling in bulk, by id or by account and date range. | `status`, `ids` or `account_id` + `start_date` + `end_date` |
| `reconcile_account` | Reports the difference between an account's cleared balance and a statement, and optionally posts the balancing entry. | `account_id`, `statement_date`, `statement_balance`, `create_adjustment` |
| `create_backup` | Copies the data folder to a timestamped zip. Read-only, so it works even while writing is locked. | `target_dir` |

### Scheduled Payments (Write)
| Tool | Description | Key Parameters |
| :--- | :--- | :--- |
| `create_reminder` | Schedules a bill, transfer or note. Stamps the reminder's id on its transaction template, so what it posts stays traceable. | `name`, `start_date`, `frequency`, transaction template |
| `update_reminder` | Changes a reminder. Setting `end_date` is how you stop one. | `id`, plus any field to change |
| `delete_reminder` | Removes a reminder, leaving posted transactions alone. Needs a confirmation token. | `id` |
| `commit_reminder` | Posts a missed occurrence. | `id`, `date`, `amount` |
| `skip_reminder_occurrence` | Marks an occurrence dealt with without posting it. | `id`, `date` |

**Amounts.** A transaction's `amount`, and each split's `amount`, are stated as the effect on the account being
posted to — money leaving an account is negative, on the transaction and on every split. The splits have to add
up to the transaction amount; a mismatch is refused rather than posted, which turns a sign mistake into an error
message instead of a wrong entry. On the way back out, `get_transactions` reports each split's `amount` from the
category's side (the double-entry view) alongside the transaction amount.

---

## 2. Resources (Contextual Data)

Resources provide the agent with a "map" of your data structure without requiring manual tool calls. These are available at connection time.

*   **`mcp://moneydance/accounts/hierarchy`** (JSON)
    *   **Purpose:** Explains the relationship between parent and child accounts.
    *   **Agent Benefit:** Allows the agent to understand that "Checking Account A" belongs to "Bank X" instantly.
*   **`mcp://moneydance/categories/full`** (JSON)
    *   **Purpose:** The complete chart of accounts for income and expenses.
    *   **Agent Benefit:** Essential for the agent to suggest accurate categorization for new transactions.
*   **`mcp://moneydance/securities/master`** (JSON)
    *   **Purpose:** A master list of every ticker and security name in the file.
    *   **Agent Benefit:** Helps the agent resolve ambiguous references to companies or assets.

---

## 3. Security & Infrastructure

Built for privacy-conscious financial management.

*   **Zero-Cloud Path:** Data is read directly from the Moneydance JVM. It never touches a third-party server or cloud bridge before reaching your local AI agent.
*   **Loopback Security:** The embedded server binds exclusively to `127.0.0.1`. It is inaccessible from your local network or the internet.
*   **Recursive Descent JSON Parser:** To maintain a zero-dependency footprint (critical for Moneydance plugin stability), we implemented a custom, high-performance JSON parser that safely handles nested financial data and escaping.
*   **Test-Driven Reliability:** Every tool and formatter is backed by unit tests, ensuring that ROI calculations and currency conversions are bit-for-bit accurate.

## 4. Example Queries

The agent handles complex queries such as:
- *"Show me my top 5 investment holdings by current value."*
- *"What is my current net worth?"*
- *"Show me my account balances as of January 1st."*
- *"Show me my 5 most recent transactions in my 'Groceries' category."*
- *"Analyze my investment performance since January 1st."*
- *"Does my net worth include the cash in my brokerage account?"*
- *"Which scheduled payments are due in the next 30 days, and can my current account cover them?"*
- *"Show me every reminder that has never been committed."*

---

## 5. Reading Results Safely

Two habits keep an agent from drawing conclusions from a partial answer.

**Paging.** `get_transactions` and `get_reminders` return an envelope, not a bare array:

```json
{ "transactions": [ ... ], "total_count": 8412, "returned": 5000,
  "offset": 0, "limit": 5000, "has_more": true, "truncated": true }
```

`total_count` is the number of matches in the whole ledger, not the number in this page. When `has_more` is true, page through with `offset` rather than treating what you have as the full set. Transactions come back oldest first so that paging is stable.

**Provenance.** Each transaction reports `source`: `downloaded` for rows that came from a bank feed (these also
carry `fitid`), `reminder` for rows a reminder posted, `manual` for everything else.

Moneydance auto-commits a reminder by copying its template and giving the copy a deterministic id — the
reminder's UUID, a dot, and the occurrence date — which is also how it refuses to post the same occurrence
twice. Those transactions report `created_by_reminder_id` and `reminder_occurrence_date`, recovered from that
id, and this server posts with the same convention. A reminder committed by hand from Moneydance's notification
window gets an ordinary random id and leaves no trace, so an absent `created_by_reminder_id` does not prove a
person typed the row. A reminder's own `last_committed_date` remains the reliable record of what it has dealt
with.


---

## 6. Writing Safely

Writing is off until you turn it on, and every layer below is on by default.

1. **Locked by default.** The server starts read-only. Writing is unlocked by ticking a box in
   **Extensions → AI Agent Bridge (MCP)**, and locks itself again when the data file closes. It is never
   persisted, so a restart is always read-only.
2. **Preview first.** Every write tool defaults to `dry_run: true`. A call that omits it returns the exact
   change it would make — account, date, payee, amounts, and a plain `ledger` line showing which way the money
   moves — and applies nothing.
3. **Confirmation tokens.** Deletions, reconcile adjustments, and batches over 25 items need the token from
   their own preview. A token works once, expires after ten minutes, and is bound to the change it previewed:
   if the book has moved since, the token stops matching and the write is refused rather than applied to
   something different.
4. **Automatic backup.** Before the first change of a session, the data folder is copied to a timestamped zip
   beside your data file. If the backup fails, the write is refused. Files are copied byte for byte, so an
   encrypted data file stays encrypted.
5. **One undoable action.** Bulk writes go into Moneydance's undo history as a single entry, so a batch can be
   backed out from **Edit → Undo**.
6. **Idempotency.** Pass `external_id` on each transaction and a repeat of the same write is skipped instead of
   doubling the register.
7. **Applied on Moneydance's own thread.** Changes are handed to the Swing event thread, which is where the
   data model and the register expect to be touched.
8. **A failure after the change says so.** Each tool marks the moment the data file actually changes. If
   anything then goes wrong — saving, or building the response — the result comes back as `applied: true` with a
   `warning` rather than as an error, because an error invites a retry that would apply the change twice. Only a
   failure before that point is reported as a failed write. **Never retry a call that returned `applied: true`;
   re-read instead.**
