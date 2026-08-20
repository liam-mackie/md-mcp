# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- **Scheduled payments**: `get_reminders` lists every reminder — including ones that have never
  fired, are scheduled in the future, or have ended — with the full recurrence rule (structured
  and raw), next due date, last committed date, auto-commit settings and the transaction template
  with its splits.
- **Forecasting**: `get_reminders_projection` returns what the reminders will post over a date
  window, with totals per account, without committing anything.
- **Paging**: `get_transactions` and `get_reminders` accept `limit` and `offset` and always report
  `total_count`, `returned`, `has_more` and `truncated`.
- **Transaction provenance**: `source` (downloaded/manual), `fitid`, `fi_id`, `date_entered`,
  `last_modified`, `reconciled_date` and `reconciled_as_of_date`.
- **Account anchors**: `start_balance`, `opening_date`, `cleared_balance` and
  `reconciling_balance`, plus opt-in `last_reconciled_date`, `last_reconciled_statement_date` and
  `last_reconciled_balance` behind `include_reconciliation`.

- **Writing, off by default**: the server can now change the data file once writing is unlocked in
  Extensions > AI Agent Bridge (MCP). Every write tool previews by default (`dry_run` true) and returns the exact
  change it would make; deletions, reconcile adjustments and batches over 25 items need the single-use
  confirmation token from that preview, which is bound to the change and expires after ten minutes; the data
  folder is copied to a timestamped zip before the first change of a session, and a failed backup refuses the
  write; each call is one entry in Moneydance's undo history; changes are applied on the Swing event thread.
- **Transaction writes**: `create_transaction`, `create_transactions` (all-or-nothing batch of up to 2000, with
  `external_id` making a repeat a skip rather than a duplicate), `update_transaction`, `delete_transaction`.
- **Reconciliation writes**: `set_transaction_status` (bulk, by id or by account and date range) and
  `reconcile_account` (reports the difference, optionally posts the balancing entry).
- **Reminder writes**: `create_reminder`, `update_reminder`, `delete_reminder`, `commit_reminder` and
  `skip_reminder_occurrence`.
- **Backups**: `create_backup`, alongside the automatic one.
- **Reminder provenance**: `get_transactions` reports `created_by_reminder_id` and `reminder_occurrence_date`
  for transactions Moneydance auto-committed from a reminder, recovered from the deterministic id it gives them
  (`<reminderUUID>.<YYYYMMDD>`), and `source` gained a `reminder` value. `commit_reminder` writes the same id,
  so committing an occurrence that is already in the register is refused rather than duplicated. Reminders
  created or updated here also stamp their id on the transaction template as a second, explicit marker.

### Changed

- **Breaking**: `get_transactions` returns an object (`{transactions, total_count, ...}`) rather
  than a bare array, so a shortened result can no longer be mistaken for a complete one.
- **Breaking**: the transaction field `check_number` is now `cheque_number`, matching the
  reminder output.
- `get_transactions` returns transactions oldest first, giving `offset` a stable order to page over.
- The build locates the Moneydance devkit whether the JARs sit directly in `plugin/lib/` or inside
  an extracted `plugin/lib/moneydance-devkit-5.1/`, and accepts a `-Pdevkit_dir=` override.
- The request size cap rose from 1MB to 16MB and the proxy timeout from 60s to 5 minutes, so a bulk write of a
  few thousand transactions fits in one call.
- Added `sign.sh`, a macOS and Linux equivalent of the Windows signing flow, and the POSIX `gradlew` the
  repository was missing, so the extension can be built and signed outside Windows.

### Fixed

- **A write that succeeded could report as a failure.** Every write tool now marks the point at which the data
  file changes. A failure after that — saving the item, or building the response — returns `applied: true` with a
  warning instead of an error, so a caller cannot be misled into retrying a change that already landed. Saving an
  already-changed item no longer throws either: it reports `persisted: false`. This surfaced as
  `update_reminder` returning a NullPointerException on every call while having applied the change correctly.
- **Signing**: `signExt` looked for the signed archive in the project directory, but the signing tool writes it
  beside the file it signed, in `dist/`. The rename therefore never happened and `dist/mcpserver.mxt` was left
  as the *unsigned* jar, with the signed `dist/s-mcpserver.mxt` sitting next to it unnoticed. The task now finds
  it in either place, verifies the finished archive contains a `signature.dict`, and fails the build if it does
  not, so an unsigned extension can no longer be released as a signed one.
- **Privacy**: the embedded server logged whole JSON-RPC request and response bodies — balances,
  payees and transaction detail — to stderr. It now logs only their size.

## [0.3.0] - 2026-05-19

### Changed

- **Accuracy**: Migrated the `get_net_worth` implementation to use the native Moneydance SDK `NetWorthCalculator` class, aligning the calculation logic with the official desktop application and updating the schema to support standard calculation options.

### Fixed

- **Stability**: Resolved Claude Desktop startup hangs by implementing robust SIGTERM/SIGINT process cleanup handlers in the `mcp-proxy.mjs` wrapper.
- **Stability**: Increased proxy HTTP timeout to 60 seconds to prevent early boot failures during JVM warmup.

## [0.2.0] - 2026-05-15

### Added

- **Account Management**: Added historical balance support and metadata visibility to `get_accounts`.
- **Portfolio Analytics**: Implemented `get_security_performance` for ROI, cost basis, and gain/loss analysis.
- **Transaction Intelligence**: Enhanced filtering and split-transaction breakdown support.

### Changed

- **SDK Hardening**: Full migration to native SDK primitives (`AccountIterator`, `TxnSearch`) for improved reliability and performance.
- **Documentation**: Standardized User Guide and added Privacy & Security compliance details.

## [0.1.0] - 2026-05-15

### Added

- Initial release with base MCP tools for Moneydance integration.
