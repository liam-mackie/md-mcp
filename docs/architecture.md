# Architecture Overview

This document describes the design decisions and architectural flow of the Moneydance MCP Server Plugin.

## Why a Plugin?

To expose Moneydance financial data to an AI agent, several approaches were considered:
- CSV/JSON Export (stale data, manual step)
- Jython Script (stale data, fragile scheduler)
- External Python Bridge (unsupported, requires unlocked files)

**The chosen approach is an embedded plugin.**
Moneydance uses a proprietary, encrypted data format. The *only* stable, supported way to read it programmatically is through the internal Java API, which is only available to code running inside the Moneydance process. A plugin allows for live data access, interactive queries, and the data never leaves the local machine.

## System Flow

```mermaid
graph LR
    subgraph Moneydance Process - JVM
        MD[Moneydance App] --> Plugin[MCP Server Plugin]
        Plugin --> DataAccess[MD Data Model API]
        Plugin --> HttpServer[Embedded HTTP Server on localhost:38867]
    end

    subgraph AI Agent - This Machine
        Agent[Antigravity Agent] -->|MCP Protocol via Stdio| Proxy[Node.js Proxy]
        Proxy -->|HTTP POST| HttpServer
    end

    style MD fill:#2d2d2d,color:#fff
    style Plugin fill:#1a5276,color:#fff
    style HttpServer fill:#117a65,color:#fff
    style Agent fill:#7d3c98,color:#fff
    style Proxy fill:#d35400,color:#fff
```

## Key Architectural Decisions

### 1. Transport: Raw HTTP Sockets
The plugin implements a raw `java.net.ServerSocket` to handle HTTP POST requests. 
- **Why?** Moneydance bundles a highly stripped-down custom Java Runtime. Standard classes like `com.sun.net.httpserver.HttpServer` are often missing. By using raw sockets, the plugin achieves **zero external dependencies** and avoids any ClassNotFound exceptions in the Moneydance JVM.
- **Port:** The server binds exclusively to `127.0.0.1:38867`.

### 2. Infrastructure: Formatter-Isolate Pattern
The plugin separates business logic from formatting.
- **Why?** Testing code inside the Moneydance JVM is difficult. By extracting the retrieval logic into plain Java classes and the formatting into isolated "Formatter" classes, we can unit-test the entire pipeline (including complex ROI calculations) without needing a running Moneydance instance.

### 3. Write Path: Plan, Preview, Apply

Write tools never mutate anything directly. Each one turns a request into a `WritePlan` — a rendered description
of the change plus the code that would make it. `WriteTool` then decides what happens to that plan: refuse it if
writing is locked, render it and stop if this is a dry run, check the confirmation token against a freshly
re-planned description, take the session backup, and only then run it on the event thread.

- **Why re-plan before applying?** The token is a fingerprint of the described change. Re-planning at apply time
  means a book that moved between preview and confirmation produces a different fingerprint, and the write is
  refused instead of being applied to something the user never saw.
- **Why plans rather than direct calls?** The safety rules live in one place, so a new write tool inherits all of
  them by describing its change rather than by remembering to check anything.

### 4. Capability: Tools & Resources
The plugin implements both **MCP Tools** (active queries) and **MCP Resources** (passive context).
- **Tools:** Use the `ToolRegistry` to route JSON-RPC requests to specific implementation classes (`GetNetWorthTool`, etc.).
- **Resources:** Use the `ResourceRegistry` to expose global snapshots (Account Hierarchy, Security Master) that the agent can read to build internal context.

### 5. Client Integration: Node.js Proxy
AI Agents (like Antigravity or Claude Desktop) natively expect MCP servers to communicate via Standard I/O (`stdio`).
- **Why?** Because the Moneydance plugin runs inside a pre-existing GUI process, it cannot be spawned as a child process by the agent. 
- **Solution:** A tiny Node.js script (`client/src/mcp-proxy.mjs`) acts as the stdio MCP server for the agent, translating incoming requests into HTTP POST requests sent to the Moneydance plugin.

## Security Model

> [!CAUTION]
> This plugin exposes your personal financial data.

- **Localhost Only:** The server binds strictly to `127.0.0.1`. It is unreachable from the local network.
- **Read-Only Until Unlocked:** Reading needs nothing. Writing is refused until it is switched on in the extension's dashboard, and switches itself off again when the data file closes. The unlock lives in memory only, so every restart begins read-only.
- **Preview Before Change:** Write tools default to `dry_run: true` and return the exact change they would make. Deletions, reconcile adjustments and large batches additionally require a single-use token bound to that preview, so a confirmed change cannot drift from the one that was shown.
- **Backed Up Before First Write:** The data folder is copied to a timestamped zip before the first change of a session; a failed backup refuses the write.
- **Applied on the Event Thread:** Mutations are handed to the Swing event thread and recorded in Moneydance's undo history, one entry per call, so a bulk write can be undone in one step.
- **Lifecycle Tied to Data File:** The server only starts when a Moneydance data file is unlocked and opened (`md:file:opened`), and shuts down immediately when the file is closed (`md:file:closing`).
