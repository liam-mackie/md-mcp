---
trigger: always_on
description: Security constraints regarding localhost binding, read-only defaults, and protecting sensitive financial data.
---
# Security & Safety

- **Read-Only Default:** Reads need no ceremony. Writes are refused unless the user has unlocked them in the dashboard for the current data file; the unlock is in-memory only and is cleared whenever a file is opened or closed.
- **Write Safeguards:** Every mutating tool extends `WriteTool` and expresses its change as a `WritePlan`. Do not write to the model from anywhere else. The guarantees a new write tool inherits, and must not weaken: `dry_run` defaults to true; deletions, reconcile adjustments and batches over the threshold require a single-use confirmation token bound to a freshly re-planned description of the change; the data folder is backed up before the first write of a session and a failed backup refuses the write; changes run on the Swing event thread; each call records one undo entry; `external_id` makes a repeated write a skip rather than a duplicate.
- **Fail Closed Before, Honest After:** When a safeguard cannot be honoured — no backup, no token, a plan that no longer matches — refuse the write and say why. Never apply a partial batch. Once the model has actually changed, the opposite rule applies: call `progress.mark()` at that moment, never let a later step throw out of the apply block, and report the change as applied with a warning. Reporting a change that landed as a failure is worse than an incomplete answer, because the caller retries it.
- **Localhost Only:** Never bind the server to `0.0.0.0`. It must always be restricted to the loopback interface (`127.0.0.1`).
- **No Secrets in Output:** Never include raw passwords, sync keys, or encryption material in MCP responses or logs.
- **No Local Caching/Logging of Financial Data:** Never log, cache, or store raw JSON-RPC payloads, standard input/output streams, transaction details, or account balances to persistent local files. Logging must be restricted to non-sensitive system diagnostics (e.g., startup, connection status, process termination) and directed to stderr.
