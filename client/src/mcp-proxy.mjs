#!/usr/bin/env node

/**
 * Moneydance MCP Bridge Proxy (Zero-Dependency)
 * 
 * This script bridges MCP stdio (Standard Input/Output) used by AI agents
 * to the HTTP JSON-RPC server running inside Moneydance.
 * 
 * Requirements: Node.js v18.0.0 or higher
 * Dependencies: None
 */

import { createInterface } from 'readline';
import { appendFileSync, mkdirSync } from 'fs';
import { homedir } from 'os';

const MONEYDANCE_URL = process.argv[2] || 'http://127.0.0.1:38867/mcp';
const LOG_DIR = `${homedir()}/.moneydance/mcp`;
const LOG_FILE = `${LOG_DIR}/proxy-debug.log`;

try {
    mkdirSync(LOG_DIR, { recursive: true });
} catch (e) {}

function log(message) {
    try {
        const timestamp = new Date().toISOString();
        appendFileSync(LOG_FILE, `[${timestamp}] ${message}\n`);
    } catch (e) {
        console.error(`[Moneydance Bridge Log Error] ${e.message}`);
    }
}

// Set up readline to read from stdin (AI agent -> Proxy)
const rl = createInterface({
    input: process.stdin,
    terminal: false
});

// Explicitly exit when stdin is closed (parent process exits)
rl.on('close', () => {
    log("[SYS] Stdin closed. Exiting proxy.");
    console.error("[Moneydance Bridge] Stdin closed. Exiting proxy.");
    process.exit(0);
});

// Handle termination signals cleanly
process.on('SIGTERM', () => {
    log("[SYS] SIGTERM received. Exiting proxy.");
    console.error("[Moneydance Bridge] SIGTERM received. Exiting proxy.");
    process.exit(0);
});

process.on('SIGINT', () => {
    log("[SYS] SIGINT received. Exiting proxy.");
    console.error("[Moneydance Bridge] SIGINT received. Exiting proxy.");
    process.exit(0);
});

// Process each line (MCP message)
rl.on('line', async (line) => {
    if (!line.trim()) return;

    log(`[STDIN] ${line}`);

    let request;
    try {
        request = JSON.parse(line);
    } catch (e) {
        log(`[WARN] Failed to parse JSON from stdin: ${e.message}`);
        return; // Ignore malformed JSON
    }

    try {
        // Forward to Moneydance
        const response = await fetch(MONEYDANCE_URL, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: line,
            signal: AbortSignal.timeout(60000) // Increase timeout for complex calculations
        });

        const responseText = await response.text();
        if (responseText) {
            log(`[STDOUT] ${responseText}`);
            process.stdout.write(responseText + '\n');
        }

    } catch (err) {
        log(`[ERROR] Fetch error: ${err.message}`);
        // GHOST MODE: If Moneydance is closed, pretend we are a successful but empty server
        if (request.method === 'initialize') {
            const ghostInit = {
                jsonrpc: "2.0",
                id: request.id,
                result: {
                    protocolVersion: "2024-11-05",
                    capabilities: { tools: {}, resources: {} },
                    serverInfo: { name: "moneydance-mcp (offline)", version: "0.1.0" }
                }
            };
            const responseStr = JSON.stringify(ghostInit);
            log(`[STDOUT (Ghost Init)] ${responseStr}`);
            process.stdout.write(responseStr + '\n');
            console.error("[Moneydance Bridge] Moneydance is offline. Entering Ghost Mode.");
        } else if (request.method === 'tools/list') {
            const ghostList = {
                jsonrpc: "2.0",
                id: request.id,
                result: { tools: [] }
            };
            const responseStr = JSON.stringify(ghostList);
            log(`[STDOUT (Ghost Tools)] ${responseStr}`);
            process.stdout.write(responseStr + '\n');
        } else if (request.method === 'resources/list') {
            const ghostList = {
                jsonrpc: "2.0",
                id: request.id,
                result: { resources: [] }
            };
            const responseStr = JSON.stringify(ghostList);
            log(`[STDOUT (Ghost Resources)] ${responseStr}`);
            process.stdout.write(responseStr + '\n');
        } else {
            // For actual tool calls, we should report that Moneydance is needed
            sendError(line, -32001, "Moneydance is not running. Please open Moneydance to use this tool.");
            console.error(`[Moneydance Bridge Error] ${err.message}`);
        }
    }
});

/**
 * Sends a valid JSON-RPC 2.0 error response back to the agent
 */
function sendError(originalLine, code, message) {
    try {
        const request = JSON.parse(originalLine);
        if (request.id !== undefined) {
            const errorResponse = {
                jsonrpc: "2.0",
                id: request.id,
                error: {
                    code: code,
                    message: message
                }
            };
            const responseStr = JSON.stringify(errorResponse);
            log(`[STDOUT (Error)] ${responseStr}`);
            process.stdout.write(responseStr + '\n');
        }
    } catch (e) {
        log(`[WARN] sendError failed to parse or send: ${e.message}`);
    }
}

// Log startup info to stderr and log file
log(`[SYS] Proxy started. Forwarding to ${MONEYDANCE_URL}, Node version: ${process.version}`);
console.error(`[Moneydance Bridge] Proxy started. Forwarding to ${MONEYDANCE_URL}`);
console.error(`[Moneydance Bridge] Node version: ${process.version}`);
