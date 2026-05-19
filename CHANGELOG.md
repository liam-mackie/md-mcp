# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]
### Changed
- **Accuracy**: Migrated the `get_net_worth` implementation to use the native Moneydance SDK `NetWorthCalculator` class, aligning the calculation logic with the official desktop application.

### Fixed
- **Stability**: Resolved Claude Desktop startup hangs by implementing robust SIGTERM/SIGINT process cleanup handlers in the `mcp-proxy.mjs` wrapper.
- **Stability**: Increased proxy HTTP timeout to 60 seconds to prevent early boot failures during JVM warmup.
- **Accuracy**: Fixed a silent fallback bug in `get_net_worth` where providing an empty filter list resulted in global aggregate calculations rather than returning `0.0`.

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
