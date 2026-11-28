"""Human-readable Markdown representation of memory files and entries."""

from __future__ import annotations

import hashlib
import re
from dataclasses import dataclass, field
from datetime import datetime, timezone

from .config import MEMORY_FILES
from .frontmatter import SCHEMA, render, split

KIND_TO_FILE = {
    "fact": "MEMORY.md",
    "convention": "MEMORY.md",
    "preference": "MEMORY.md",
    "decision": "DECISIONS.md",
    "bug-fix": "DECISIONS.md",
    "session": "SESSION_LOG.md",
    "snapshot": "CODEBASE_MAP.md",
}

FILE_PURPOSE = {
    "MEMORY.md": "Durable architecture notes, conventions, and user preferences.",
    "SESSION_LOG.md": "Compressed session summaries, newest first.",
    "DECISIONS.md": "Tracked technical choices, fixes, and their timestamps.",
    "CODEBASE_MAP.md": "Generated repository snapshot; refreshed on demand.",
}

HEADING_RE = re.compile(r"^##\s+\[([^\]]+)\]\s+(.+?)\s*$")
COMMENT_RE = re.compile(r"<!--\s*([\w-]+):\s*(.*?)\s*-->")


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def _normalize(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip().casefold()


def fingerprint(kind: str, title: str, body: str) -> str:
    """Stable identity for deduplication, independent of timestamps."""
    payload = f"{kind}\n{_normalize(title)}\n{_normalize(body)}"
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()[:16]


def stable_id(file_name: str, title: str) -> str:
    payload = f"{file_name}|{_normalize(title)}".encode("utf-8")
    return "mem-" + hashlib.sha1(payload).hexdigest()[:10]  # noqa: S324 - non-security id


@dataclass
class MemoryEntry:
    id: str
    kind: str
    title: str
    body: str
    tags: tuple[str, ...] = field(default_factory=tuple)
    created: str = field(default_factory=now_iso)
    updated: str = field(default_factory=now_iso)
    fingerprint: str = ""
    source: str = "agent"
    file: str = "MEMORY.md"

    def __post_init__(self) -> None:
        if not self.fingerprint:
            self.fingerprint = fingerprint(self.kind, self.title, self.body)
        if not self.id:
            self.id = stable_id(self.file, self.title)

    def to_markdown(self) -> str:
        tags = ", ".join(self.tags)
        lines = [
            f"## [{self.kind}] {self.title}",
            f"<!-- id: {self.id} -->",
            f"<!-- tags: {tags} -->",
            f"<!-- created: {self.created} -->",
            f"<!-- updated: {self.updated} -->",
            f"<!-- fingerprint: {self.fingerprint} -->",
            f"<!-- source: {self.source} -->",
            "",
            self.body.strip(),
            "",
        ]
        return "\n".join(lines)

    @classmethod
    def from_block(cls, block: str, file_name: str) -> "MemoryEntry | None":
        lines = block.splitlines()
        heading = None
        for index, line in enumerate(lines):
            match = HEADING_RE.match(line.strip())
            if match:
                heading = match
                content = lines[index + 1 :]
                break
        if heading is None:
            return None
        meta: dict[str, str] = {}
        body_lines: list[str] = []
        for line in content:
            match = COMMENT_RE.search(line)
            if match and not line.lstrip().startswith("#"):
                meta[match.group(1)] = match.group(2)
            else:
                body_lines.append(line)
        kind, title = heading.group(1).strip(), heading.group(2).strip()
        tags = tuple(p.strip() for p in meta.get("tags", "").split(",") if p.strip())
        return cls(
            id=meta.get("id") or stable_id(file_name, title),
            kind=kind,
            title=title,
            body="\n".join(body_lines).strip(),
            tags=tags,
            created=meta.get("created") or now_iso(),
            updated=meta.get("updated") or meta.get("created") or now_iso(),
            fingerprint=meta.get("fingerprint") or fingerprint(kind, title, "\n".join(body_lines)),
            source=meta.get("source") or "agent",
            file=file_name,
        )


def parse_document(text: str, file_name: str) -> list[MemoryEntry]:
    """Parse a memory Markdown file into entries, ignoring the preamble."""
    _, body = split(text)
    blocks = re.split(r"(?=^##\s+\[[^\]]+\])", body, flags=re.MULTILINE)
    entries: list[MemoryEntry] = []
    for block in blocks:
        entry = MemoryEntry.from_block(block, file_name)
        if entry is not None:
            entries.append(entry)
    return entries


def render_document(file_name: str, entries: list[MemoryEntry]) -> str:
    if file_name not in MEMORY_FILES:
        raise ValueError(f"unknown memory file: {file_name}")
    updated = max((entry.updated for entry in entries), default=now_iso())
    meta = {
        "schema": SCHEMA,
        "file": file_name,
        "updated": updated,
        "entries": len(entries),
    }
    lines = [f"# {file_name}", "", FILE_PURPOSE[file_name], ""]
    lines.extend(entry.to_markdown() for entry in entries)
    return render(meta, "\n".join(lines))
