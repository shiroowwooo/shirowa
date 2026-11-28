"""Configuration for the standalone workspace memory tool.

Settings are resolved in this order: explicit argument, ``AI_MEMORY_DIR``
environment variable, ``.ai-memory/config.json``, then built-in defaults.
"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass
from pathlib import Path

DEFAULT_DIRECTORY = ".ai-memory"
MEMORY_FILES = (
    "MEMORY.md",
    "SESSION_LOG.md",
    "DECISIONS.md",
    "CODEBASE_MAP.md",
)


@dataclass(frozen=True)
class MemoryConfig:
    """Bounded, local-only configuration. No network or model settings."""

    directory: Path
    context_budget_chars: int = 2200
    top_k: int = 5
    embedding_dim: int = 96
    max_entry_chars: int = 700
    map_max_files: int = 700
    map_max_age_seconds: int = 3600

    @classmethod
    def load(
        cls,
        directory: str | Path | None = None,
        root: str | Path | None = None,
    ) -> "MemoryConfig":
        """Load configuration relative to ``root`` (defaults to cwd)."""
        project_root = Path(root or Path.cwd()).resolve()
        selected = directory or os.environ.get("AI_MEMORY_DIR") or DEFAULT_DIRECTORY
        path = Path(selected).expanduser()
        if not path.is_absolute():
            path = project_root / path
        path = path.resolve()

        raw: dict[str, object] = {}
        config_file = path / "config.json"
        if config_file.is_file():
            try:
                loaded = json.loads(config_file.read_text(encoding="utf-8"))
                if isinstance(loaded, dict):
                    raw = loaded
            except (OSError, json.JSONDecodeError, UnicodeDecodeError):
                # A broken config must not prevent local memory from working.
                raw = {}

        def bounded(key: str, default: int, minimum: int, maximum: int) -> int:
            value = raw.get(key, default)
            try:
                return max(minimum, min(maximum, int(value)))
            except (TypeError, ValueError):
                return default

        return cls(
            directory=path,
            context_budget_chars=bounded("context_budget_chars", 2200, 200, 20000),
            top_k=bounded("top_k", 5, 1, 20),
            embedding_dim=bounded("embedding_dim", 96, 16, 512),
            max_entry_chars=bounded("max_entry_chars", 700, 80, 5000),
            map_max_files=bounded("map_max_files", 700, 20, 5000),
            map_max_age_seconds=bounded("map_max_age_seconds", 3600, 0, 86400),
        )
