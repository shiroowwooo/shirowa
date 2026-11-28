"""Command-line entrypoint: python3 -m tools.workspace_memory <command>."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from . import __version__
from .codebase_map import refresh_map
from .config import MemoryConfig
from .mcp import McpServer
from .reflection import reflect
from .store import MemoryStore
from .suggestions import suggest_next_steps

FILE_CHOICES = ("all", "MEMORY.md", "SESSION_LOG.md", "DECISIONS.md", "CODEBASE_MAP.md",
                "MEMORY", "SESSION_LOG", "DECISIONS", "CODEBASE_MAP")


def _file_name(value: str) -> str:
    aliases = {
        "MEMORY": "MEMORY.md",
        "SESSION_LOG": "SESSION_LOG.md",
        "DECISIONS": "DECISIONS.md",
        "CODEBASE_MAP": "CODEBASE_MAP.md",
    }
    return aliases.get(value, value)


def _body(value: str) -> str:
    return sys.stdin.read() if value == "-" else value


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="python3 -m tools.workspace_memory",
        description="Local-first workspace memory engine and MCP bridge.",
    )
    parser.add_argument("--dir", dest="directory", help="memory directory (default: .ai-memory)")
    parser.add_argument("--version", action="version", version=f"workspace-memory {__version__}")
    commands = parser.add_subparsers(dest="command", required=True)

    commands.add_parser("init", help="create memory files if missing")

    read = commands.add_parser("read", help="read stored entries")
    read.add_argument("--file", choices=FILE_CHOICES, default="all")
    read.add_argument("--id")
    read.add_argument("--limit", type=int)
    read.add_argument("--json", action="store_true")

    write = commands.add_parser("write", help="append an entry")
    write.add_argument("--kind", required=True)
    write.add_argument("--title", required=True)
    write.add_argument("--body", required=True, help="text, or - to read stdin")
    write.add_argument("--tags", default="")
    write.add_argument("--file")
    write.add_argument("--dedupe", action="store_true")

    update = commands.add_parser("update", help="update an entry by id")
    update.add_argument("--id", required=True)
    update.add_argument("--title")
    update.add_argument("--body")
    update.add_argument("--tags")

    search = commands.add_parser("search", help="hybrid memory search")
    search.add_argument("query")
    search.add_argument("--top-k", type=int)
    search.add_argument("--json", action="store_true")

    context = commands.add_parser("context", help="build a budgeted context block")
    context.add_argument("query", nargs="?", default="")
    context.add_argument("--max-chars", type=int)

    reflect_cmd = commands.add_parser("reflect", help="extract and store new facts")
    reflect_cmd.add_argument("--input", default="-", help="file path or - for stdin")
    reflect_cmd.add_argument("--session", help="optional compressed session summary")

    map_cmd = commands.add_parser("map", help="generate/refresh the repository map")
    map_cmd.add_argument("--refresh", action="store_true", help="force regeneration")
    map_cmd.add_argument("--root", help="repository root (default: parent of memory dir)")

    suggest = commands.add_parser("suggest", help="proactive next-step suggestions")
    suggest.add_argument("task")
    suggest.add_argument("--max", type=int, default=3)

    commands.add_parser("serve", help="run the MCP stdio server")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    config = MemoryConfig.load(args.directory)
    store = MemoryStore(config)

    if args.command == "init":
        print(f"Memory ready at {config.directory}: {store.counts()}")
    elif args.command == "read":
        entries = store.read(_file_name(args.file), entry_id=args.id, limit=args.limit)
        if args.json:
            print(json.dumps([entry.__dict__ for entry in entries], ensure_ascii=False, indent=2))
        else:
            for entry in entries:
                print(f"## [{entry.kind}] {entry.title} ({entry.id})\n{entry.body}\n")
    elif args.command == "write":
        entry = store.write(
            kind=args.kind,
            title=args.title,
            body=_body(args.body),
            tags=[tag.strip() for tag in args.tags.split(",") if tag.strip()],
            file=_file_name(args.file) if args.file else None,
            dedupe=args.dedupe,
        )
        print(f"{entry.id} -> {entry.file}")
    elif args.command == "update":
        entry = store.update(
            entry_id=args.id,
            title=args.title,
            body=_body(args.body) if args.body else None,
            tags=[tag.strip() for tag in args.tags.split(",") if tag.strip()] if args.tags else None,
        )
        if entry is None:
            print(f"No entry with id {args.id}", file=sys.stderr)
            return 1
        print(f"Updated {entry.id}")
    elif args.command == "search":
        results = store.search(args.query, top_k=args.top_k)
        if args.json:
            print(json.dumps(
                [
                    {"id": r.entry.id, "title": r.entry.title, "score": r.score,
                     "lexical": r.lexical, "semantic": r.semantic, "body": r.entry.body}
                    for r in results
                ],
                ensure_ascii=False,
                indent=2,
            ))
        else:
            for result in results:
                print(f"[{result.score:.2f}] ({result.entry.id}) {result.entry.title}\n{result.entry.body}\n")
    elif args.command == "context":
        print(store.context(args.query, max_chars=args.max_chars), end="")
    elif args.command == "reflect":
        text = sys.stdin.read() if args.input == "-" else Path(args.input).read_text(encoding="utf-8")
        result = reflect(store, text, session_summary=args.session)
        print(f"created={len(result.created)} skipped={result.skipped}")
        for entry in result.created:
            print(f"+ {entry.id} [{entry.kind}] {entry.title}")
    elif args.command == "map":
        refreshed = refresh_map(store, root=args.root, force=args.refresh)
        entries = store.read(file="CODEBASE_MAP.md")
        print(f"{'refreshed' if refreshed else 'reused'} {config.directory / 'CODEBASE_MAP.md'}")
        if entries:
            print(f"snapshot chars={len(entries[0].body)}")
    elif args.command == "suggest":
        for index, item in enumerate(
            suggest_next_steps(store, args.task, max_suggestions=args.max), start=1
        ):
            print(f"{index}. {item['title']} — {item['why']}\n   Action: {item['action']}")
    elif args.command == "serve":
        McpServer(store, root=config.directory.parent).run()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
