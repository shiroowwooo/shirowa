"""Post-task reflection: extract durable facts without duplicating memory."""

from __future__ import annotations

import re
from dataclasses import dataclass, field

from .documents import KIND_TO_FILE, MemoryEntry

EXPLICIT_RE = re.compile(
    r"^\s*(?:[-*]\s+)?\[(?P<kind>fact|decision|bug[- ]fix|preference|convention|session)\]\s*(?P<text>.+)$",
    re.IGNORECASE,
)
LABEL_RE = re.compile(
    r"^\s*(?:[-*]\s+)?"
    r"(?P<label>remember(?:\s+that)?|prefer|use|decided?|fixed?|bug|workaround|session|convention)"
    r"\s*[:\-]?\s+(?P<text>.+)$",
    re.IGNORECASE,
)
LABEL_TO_KIND = {
    "remember": "fact",
    "remember that": "fact",
    "prefer": "preference",
    "use": "convention",
    "decide": "decision",
    "decided": "decision",
    "fix": "bug-fix",
    "fixed": "bug-fix",
    "bug": "bug-fix",
    "workaround": "bug-fix",
    "session": "session",
    "convention": "convention",
}


@dataclass
class ReflectionResult:
    created: list[MemoryEntry] = field(default_factory=list)
    skipped: int = 0


def _normalize_kind(raw: str) -> str:
    return raw.strip().casefold().replace(" ", "-")


def _title_for(text: str) -> str:
    first = re.split(r"(?<=[.!?])\s| — | – |: ", text.strip(), maxsplit=1)[0]
    return first[:72].rstrip(" .;,")


def extract_candidates(text: str) -> list[tuple[str, str]]:
    """Extract ``(kind, statement)`` pairs from explicit reflection markers."""
    candidates: list[tuple[str, str]] = []
    for raw_line in text.splitlines():
        line = raw_line.strip()
        explicit = EXPLICIT_RE.match(line)
        if explicit:
            kind = _normalize_kind(explicit.group("kind"))
            statement = explicit.group("text").strip()
        else:
            labeled = LABEL_RE.match(line)
            if not labeled:
                continue
            kind = LABEL_TO_KIND.get(labeled.group("label").strip().casefold(), "fact")
            statement = labeled.group("text").strip()
        statement = statement.strip(" -:;")
        if len(statement) >= 8:
            candidates.append((kind, statement))
    return candidates[:40]


def reflect(
    store,
    text: str,
    session_summary: str | None = None,
    similarity_threshold: float = 0.92,
) -> ReflectionResult:
    """Store new facts/fixes/preferences, skipping entries already known."""
    result = ReflectionResult()
    candidates = extract_candidates(text)
    if session_summary and len(session_summary.strip()) >= 8:
        candidates.append(("session", session_summary.strip()))

    for kind, statement in candidates:
        file_name = KIND_TO_FILE.get(kind, "MEMORY.md")
        candidate = {
            "kind": kind,
            "title": _title_for(statement),
            "body": statement,
            "tags": ("reflection", kind),
            "source": "reflection",
            "file": file_name,
        }
        entry = store.add_if_new(candidate, threshold=similarity_threshold)
        if entry is None:
            result.skipped += 1
        else:
            result.created.append(entry)
    return result
