"""Local-first, file-backed workspace memory store."""

from __future__ import annotations

import os
import tempfile
import threading
from pathlib import Path
from typing import Any, Iterable

from .config import MEMORY_FILES, MemoryConfig
from .context import build_context
from .documents import (
    KIND_TO_FILE,
    MemoryEntry,
    fingerprint,
    now_iso,
    parse_document,
    render_document,
)
from .retrieval import HashedEmbeddingProvider, HybridResult, cosine, hybrid_search


class MemoryStore:
    """CRUD + search over human-readable Markdown files.

    All writes are atomic (temp file + ``os.replace``) and guarded by a lock so
    an interrupted process cannot leave a half-written memory file.
    """

    def __init__(self, config: MemoryConfig) -> None:
        self.config = config
        self._lock = threading.RLock()
        self.initialize()

    def initialize(self) -> None:
        self.config.directory.mkdir(parents=True, exist_ok=True)
        with self._lock:
            for file_name in MEMORY_FILES:
                path = self._path(file_name)
                if not path.exists():
                    self._write_text(path, render_document(file_name, []))

    def _path(self, file_name: str) -> Path:
        if file_name not in MEMORY_FILES:
            raise ValueError(f"unknown memory file: {file_name}")
        return self.config.directory / file_name

    @staticmethod
    def _write_text(path: Path, text: str) -> None:
        descriptor, temporary = tempfile.mkstemp(
            prefix=f".{path.name}.", suffix=".tmp", dir=str(path.parent)
        )
        try:
            with os.fdopen(descriptor, "w", encoding="utf-8") as handle:
                handle.write(text)
                handle.flush()
                os.fsync(handle.fileno())
            os.replace(temporary, path)
        except BaseException:
            if os.path.exists(temporary):
                os.unlink(temporary)
            raise

    def _load(self, file_name: str) -> list[MemoryEntry]:
        try:
            text = self._path(file_name).read_text(encoding="utf-8")
        except FileNotFoundError:
            return []
        return parse_document(text, file_name)

    def _save(self, file_name: str, entries: Iterable[MemoryEntry]) -> None:
        self._write_text(self._path(file_name), render_document(file_name, list(entries)))

    def read(
        self,
        file: str = "all",
        entry_id: str | None = None,
        limit: int | None = None,
    ) -> list[MemoryEntry]:
        names = MEMORY_FILES if file == "all" else (file,)
        with self._lock:
            entries = [entry for name in names for entry in self._load(name)]
        if entry_id:
            entries = [entry for entry in entries if entry.id == entry_id]
        if limit is not None and limit >= 0:
            entries = entries[:limit]
        return entries

    def write(
        self,
        kind: str,
        title: str,
        body: str,
        tags: Iterable[str] = (),
        source: str = "agent",
        file: str | None = None,
        dedupe: bool = False,
    ) -> MemoryEntry:
        file_name = file or KIND_TO_FILE.get(kind, "MEMORY.md")
        if file_name not in MEMORY_FILES:
            raise ValueError(f"unknown memory file: {file_name}")
        if not title.strip() or not body.strip():
            raise ValueError("memory entries require a title and body")
        entry_fp = fingerprint(kind, title, body)
        with self._lock:
            entries = self._load(file_name)
            if dedupe and any(existing.fingerprint == entry_fp for existing in entries):
                return next(existing for existing in entries if existing.fingerprint == entry_fp)
            timestamp = now_iso()
            entry = MemoryEntry(
                id="",
                kind=kind,
                title=title.strip(),
                body=body.strip(),
                tags=tuple(tags),
                created=timestamp,
                updated=timestamp,
                fingerprint=entry_fp,
                source=source,
                file=file_name,
            )
            entries.append(entry)
            self._save(file_name, entries)
            return entry

    def update(
        self,
        entry_id: str,
        title: str | None = None,
        body: str | None = None,
        tags: Iterable[str] | None = None,
    ) -> MemoryEntry | None:
        with self._lock:
            for file_name in MEMORY_FILES:
                entries = self._load(file_name)
                for index, entry in enumerate(entries):
                    if entry.id != entry_id:
                        continue
                    new_title = title.strip() if title is not None else entry.title
                    new_body = body.strip() if body is not None else entry.body
                    if not new_title or not new_body:
                        raise ValueError("memory entries require a title and body")
                    updated = MemoryEntry(
                        id=entry.id,
                        kind=entry.kind,
                        title=new_title,
                        body=new_body,
                        tags=tuple(tags) if tags is not None else entry.tags,
                        created=entry.created,
                        updated=now_iso(),
                        source=entry.source,
                        file=file_name,
                    )
                    entries[index] = updated
                    self._save(file_name, entries)
                    return updated
        return None

    def forget(self, entry_id: str | None = None, fingerprint_value: str | None = None) -> int:
        """Remove matching entries; return the number removed."""
        if not entry_id and not fingerprint_value:
            raise ValueError("forget requires an id or fingerprint")
        removed = 0
        with self._lock:
            for file_name in MEMORY_FILES:
                entries = self._load(file_name)
                remaining = [
                    entry
                    for entry in entries
                    if not (
                        (entry_id and entry.id == entry_id)
                        or (fingerprint_value and entry.fingerprint == fingerprint_value)
                    )
                ]
                removed += len(entries) - len(remaining)
                if len(remaining) != len(entries):
                    self._save(file_name, remaining)
        return removed

    def replace_file(self, file_name: str, entries: Iterable[MemoryEntry]) -> None:
        with self._lock:
            self._save(file_name, entries)

    def search(
        self,
        query: str,
        top_k: int | None = None,
        files: Iterable[str] | None = None,
    ) -> list[HybridResult]:
        limit = self.config.top_k if top_k is None else top_k
        names = tuple(files) if files is not None else MEMORY_FILES
        with self._lock:
            entries = [entry for name in names for entry in self._load(name)]
        return hybrid_search(
            entries,
            query,
            top_k=limit,
            embedding_dim=self.config.embedding_dim,
        )

    def context(self, query: str = "", max_chars: int | None = None, top_k: int | None = None) -> str:
        results = self.search(query, top_k=top_k or self.config.top_k)
        return build_context(
            results,
            max_chars=max_chars or self.config.context_budget_chars,
            max_entry_chars=self.config.max_entry_chars,
            top_k=top_k or self.config.top_k,
        )

    def add_if_new(self, candidate: dict[str, Any], threshold: float = 0.92) -> MemoryEntry | None:
        """Write a candidate only if no identical or near-identive entry exists."""
        kind = candidate.get("kind", "fact")
        title = str(candidate.get("title", "")).strip()
        body = str(candidate.get("body", "")).strip()
        if not title or not body:
            return None
        candidate_fp = fingerprint(kind, title, body)
        provider = HashedEmbeddingProvider(self.config.embedding_dim)
        candidate_vector = provider.embed(f"{title} {body}")
        with self._lock:
            for entry in self.read():
                if entry.fingerprint == candidate_fp:
                    return None
                if cosine(candidate_vector, provider.embed(f"{entry.title} {entry.body}")) >= threshold:
                    return None
        return self.write(
            kind=kind,
            title=title,
            body=body,
            tags=candidate.get("tags", ()),
            source=str(candidate.get("source", "reflection")),
            file=candidate.get("file"),
        )

    def counts(self) -> dict[str, int]:
        with self._lock:
            return {name: len(self._load(name)) for name in MEMORY_FILES}
