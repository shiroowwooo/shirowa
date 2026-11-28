#!/usr/bin/env bash
# MCP stdio launcher for Claude Desktop, Cursor, and other MCP clients.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
exec python3 -m tools.workspace_memory --dir "${AI_MEMORY_DIR:-$ROOT/.ai-memory}" serve
