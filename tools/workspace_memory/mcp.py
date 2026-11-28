"""MCP stdio bridge (JSON-RPC 2.0, line-delimited messages)."""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any, TextIO

from . import __version__
from .codebase_map import refresh_map
from .store import MemoryStore
from .suggestions import suggest_next_steps

PROTOCOL_VERSION = "2024-11-05"
SERVER_NAME = "shirowa-workspace-memory"

TOOLS: list[dict[str, Any]] = [
    {
        "name": "memory_read",
        "description": "Read memory entries from MEMORY.md, SESSION_LOG.md, DECISIONS.md, or all files.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "file": {"type": "string", "enum": ["all", "MEMORY.md", "SESSION_LOG.md", "DECISIONS.md", "CODEBASE_MAP.md"], "default": "all"},
                "id": {"type": "string", "description": "Return a single entry by id."},
                "limit": {"type": "integer", "minimum": 0},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "memory_write",
        "description": "Append a new durable memory entry (Markdown + YAML frontmatter on disk).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "kind": {"type": "string", "enum": ["fact", "convention", "preference", "decision", "bug-fix", "session"]},
                "title": {"type": "string"},
                "body": {"type": "string"},
                "tags": {"type": "array", "items": {"type": "string"}},
            },
            "required": ["kind", "title", "body"],
            "additionalProperties": False,
        },
    },
    {
        "name": "memory_update",
        "description": "Update an existing memory entry in place by id.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "id": {"type": "string"},
                "title": {"type": "string"},
                "body": {"type": "string"},
                "tags": {"type": "array", "items": {"type": "string"}},
            },
            "required": ["id"],
            "additionalProperties": False,
        },
    },
    {
        "name": "memory_search",
        "description": "Hybrid keyword + local embedding search over workspace memory.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "query": {"type": "string"},
                "top_k": {"type": "integer", "minimum": 1, "maximum": 20},
            },
            "required": ["query"],
            "additionalProperties": False,
        },
    },
    {
        "name": "memory_forget",
        "description": "Remove a memory entry by id.",
        "inputSchema": {
            "type": "object",
            "properties": {"id": {"type": "string"}},
            "required": ["id"],
            "additionalProperties": False,
        },
    },
    {
        "name": "codebase_map",
        "description": "Generate or refresh the bounded repository map (tree, symbols, entry points, git diffs).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "refresh": {"type": "boolean", "default": True},
                "root": {"type": "string", "description": "Repository root; defaults to the memory directory's parent."},
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "suggest_next_steps",
        "description": "Produce 2–3 actionable follow-ups from the task and workspace memory.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "task": {"type": "string"},
                "max_suggestions": {"type": "integer", "minimum": 1, "maximum": 3},
            },
            "required": ["task"],
            "additionalProperties": False,
        },
    },
]

TOOL_NAMES = frozenset(tool["name"] for tool in TOOLS)


def text_result(text: str, is_error: bool = False) -> dict[str, Any]:
    result: dict[str, Any] = {"content": [{"type": "text", "text": text}]}
    if is_error:
        result["isError"] = True
    return result


class McpServer:
    """Minimal MCP server over stdin/stdout."""

    def __init__(self, store: MemoryStore, root: Path | str | None = None) -> None:
        self.store = store
        self.root = root

    def handle(self, message: dict[str, Any]) -> dict[str, Any] | None:
        request_id = message.get("id")
        method = message.get("method")
        try:
            if method == "initialize":
                params = message.get("params") or {}
                version = params.get("protocolVersion") or PROTOCOL_VERSION
                result: dict[str, Any] = {
                    "protocolVersion": version,
                    "capabilities": {"tools": {"listChanged": False}},
                    "serverInfo": {"name": SERVER_NAME, "version": __version__},
                }
            elif method in ("notifications/initialized", "initialized"):
                return None
            elif method == "ping":
                result = {}
            elif method == "tools/list":
                result = {"tools": TOOLS}
            elif method == "tools/call":
                result = self._call_tool(message.get("params") or {})
            else:
                return self._error(request_id, -32601, f"Method not found: {method}")
        except Exception as error:  # keep the stdio channel alive on tool errors
            return self._error(request_id, -32603, f"{type(error).__name__}: {error}")
        if request_id is None:
            return None
        return {"jsonrpc": "2.0", "id": request_id, "result": result}

    @staticmethod
    def _error(request_id: Any, code: int, message: str) -> dict[str, Any]:
        return {
            "jsonrpc": "2.0",
            "id": request_id,
            "error": {"code": code, "message": message},
        }

    def _call_tool(self, params: dict[str, Any]) -> dict[str, Any]:
        name = params.get("name")
        arguments = params.get("arguments") or {}
        if name not in TOOL_NAMES:
            return text_result(f"Unknown tool: {name}", is_error=True)
        if not isinstance(arguments, dict):
            return text_result("Tool arguments must be an object.", is_error=True)
        try:
            if name == "memory_read":
                entries = self.store.read(
                    file=arguments.get("file", "all"),
                    entry_id=arguments.get("id"),
                    limit=arguments.get("limit"),
                )
                text = "\n\n".join(
                    f"## [{entry.kind}] {entry.title} ({entry.id})\n{entry.body}"
                    for entry in entries
                ) or "No memory entries found."
            elif name == "memory_write":
                entry = self.store.write(
                    kind=arguments["kind"],
                    title=arguments["title"],
                    body=arguments["body"],
                    tags=arguments.get("tags", ()),
                )
                text = f"Wrote {entry.file}: {entry.id} ({entry.kind})"
            elif name == "memory_update":
                entry = self.store.update(
                    entry_id=arguments["id"],
                    title=arguments.get("title"),
                    body=arguments.get("body"),
                    tags=arguments.get("tags"),
                )
                if entry is None:
                    return text_result(f"No entry with id {arguments['id']}", is_error=True)
                text = f"Updated {entry.file}: {entry.id}"
            elif name == "memory_search":
                results = self.store.search(
                    arguments["query"], top_k=arguments.get("top_k")
                )
                text = "\n\n".join(
                    f"[{result.score:.2f}] ({result.entry.id}) {result.entry.title}\n{result.entry.body}"
                    for result in results
                ) or "No matching memory entries."
            elif name == "memory_forget":
                removed = self.store.forget(entry_id=arguments["id"])
                text = f"Removed {removed} entry/entries."
            elif name == "codebase_map":
                refreshed = refresh_map(self.store, root=self.root or arguments.get("root"), force=arguments.get("refresh", True))
                entries = self.store.read(file="CODEBASE_MAP.md")
                text = (entries[0].body if entries else "No map available.") + (
                    "\n\n(map refreshed)" if refreshed else "\n\n(map reused; still fresh)"
                )
            else:
                suggestions = suggest_next_steps(
                    self.store,
                    arguments["task"],
                    max_suggestions=arguments.get("max_suggestions", 3),
                )
                text = "\n\n".join(
                    f"{index}. {item['title']} — {item['why']}\n   Action: {item['action']}"
                    for index, item in enumerate(suggestions, start=1)
                )
            return text_result(text)
        except (KeyError, TypeError, ValueError) as error:
            return text_result(f"Invalid arguments: {error}", is_error=True)

    def run(self, stdin: TextIO | None = None, stdout: TextIO | None = None) -> None:
        source = stdin or sys.stdin
        destination = stdout or sys.stdout
        for line in source:
            if not line.strip():
                continue
            try:
                message = json.loads(line)
            except json.JSONDecodeError:
                response = self._error(None, -32700, "Parse error: invalid JSON")
            else:
                response = self.handle(message) if isinstance(message, dict) else self._error(None, -32600, "Invalid request")
            if response is not None:
                destination.write(json.dumps(response, ensure_ascii=False) + "\n")
                destination.flush()
