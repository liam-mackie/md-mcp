# Moneydance MCP Server Roadmap & Capabilities

This document tracks the evolution of the Moneydance MCP integration.

## [x] Phase 1: Core Read-Only Access

These tools allow the agent to answer basic financial questions.

- [x] `get_net_worth`: Total assets, liabilities, and net worth.
- [x] `get_accounts`: Lists bank, credit card, investment, and loan accounts.
- [x] `get_categories`: Lists income and expense categories.
- [x] `get_transactions`: Multi-criteria search across the ledger.

## [x] Phase 2: Investments & Analytics

- [x] **Hardened Infrastructure**: Custom recursive descent `JsonParser` and structured builders.
- [x] **Portfolio Tools**:
  - [x] `get_investments`: Security holdings and current values.
  - [x] `get_currencies`: FX rate discovery.
- [x] **Performance Tools**:
  - [x] `get_security_prices`: Historical price snapshots.
  - [x] `get_security_performance`: ROI analysis and transaction history.

## [x] Phase 2.5: Contextual Resources

- [x] **Resource Primitives**:
  - [x] `mcp://moneydance/accounts/hierarchy`: Full account tree (JSON).
  - [x] `mcp://moneydance/categories/full`: Comprehensive category map (JSON).
  - [x] `mcp://moneydance/securities/master`: Security metadata master list (JSON).

## [x] Phase 2.6: Hardened SDK (Audit & High-Fidelity)

- [x] **High-Fidelity Metadata**:
  - [x] Institutional account metadata (Ticker, Account Numbers, Interest Rates).
  - [x] Transaction-level audit data (Splits, Tags, Clearing Status).
- [x] **Native Performance**:
  - [x] Native gain/loss and cost basis calculation using `InvestUtil`.
  - [x] Aggregated position performance across multiple investment accounts.
- [x] **TDD Hardening**: Dynamic proxy-based test suite for SDK binary isolation.

## [x] Phase 3: Scheduling & Provenance (Read)

Closes the read gaps that made forecast indistinguishable from fact.

- [x] `get_reminders`: every scheduled reminder, including never-fired, future and ended ones,
      with the full recurrence rule rather than a label.
- [x] `get_reminders_projection`: what the reminders will post over a window, with totals per account.
- [x] **Paging**: `get_transactions` and `get_reminders` return `total_count`, `has_more` and
      `truncated` instead of silently stopping at a cap.
- [x] **Provenance on transactions**: `source` (downloaded/manual), `fitid`, `date_entered`,
      `reconciled_date`, `last_modified`.
- [x] **Account anchors**: `start_balance`, `opening_date`, `cleared_balance`,
      `reconciling_balance`, and opt-in last-reconciled date and balance.

> **How reminder provenance actually works:** auto-committing stamps the new transaction's own id
> as `<reminderUUID>.<YYYYMMDD>` (`ReminderSet.checkAutoCommits`), which is both a back-reference
> and Moneydance's guard against posting an occurrence twice. `get_transactions` recovers
> `created_by_reminder_id` and `reminder_occurrence_date` from it, and `commit_reminder` writes the
> same id. Committing by hand from the notification window stamps nothing, so those reminders stay
> untraceable.

## [x] Phase 4: Guarded Writes

Writing is locked until the user unlocks it in the dashboard, previews by default, and fails closed.

- [x] **Safety layer first**: `WriteTool` / `WritePlan`, in-memory unlock (`WriteAccess`), `dry_run` defaulting
      to true, single-use confirmation tokens bound to a re-planned description, automatic backup before the
      first write of a session, one undo entry per call, changes applied on the Swing event thread.
- [x] **Transactions**: `create_transaction`, `create_transactions` (all-or-nothing batch, `external_id`
      idempotency), `update_transaction`, `delete_transaction`.
- [x] **Reconciliation**: `set_transaction_status` (bulk, by id or account and date range),
      `reconcile_account` (difference, optional balancing entry).
- [x] **Reminders**: `create_reminder`, `update_reminder`, `delete_reminder`, `commit_reminder`,
      `skip_reminder_occurrence`.
- [x] **Backups**: `create_backup`, plus the automatic one.
- [x] **Reminder provenance**: reminders stamp their id on their transaction template, and Moneydance commits by
      copying that template, so transactions posted from a reminder from now on report `created_by_reminder_id`.

> **Not done, and why:** `import_transactions` reusing Moneydance's own importer. The OFX and QIF import
> machinery is not in the plugin API — only a file-based `Main.importQIFIntoAccount` and a CSV
> `SnapshotImporter`, neither of which exposes a duplicate policy, and both of which want financial data written
> to a temporary file. `create_transactions` with `external_id` covers the same ground without that.

## [ ] Future Roadmap
>
> **Security Note:** Write operations require explicit user approval and are architected as "Human-in-the-loop."

- [ ] **Security Price Updates**: Tool to push historical/current prices for any security.
- [ ] **Budget Analysis**: `get_budgets` to compare actual spending against limits.
- [ ] **Prompts Library**: Pre-built AI prompts for "Portfolio Audits" and "Tax Prep."
- [/] **AI Skills Library**: [Subscription Finder](skills/subscription-finder/) (Standard Format Complete).

---

## Technical Foundation

- **Zero-Dependency Java**: Runs in any Moneydance environment (Java 17+).
- **Formatter-Isolate Pattern**: Business logic is separated from formatting for 100% unit testability.
- **Hardened JSON Stack**: Custom recursive-descent parser for classloader safety.
- **JSON-RPC 2.0**: Strict adherence to the MCP specification.
