"""Lightweight, bounded repository map generation and auto-refresh."""

from __future__ import annotations

import re
import subprocess
from datetime import datetime, timezone
from pathlib import Path

from . import frontmatter
from .config import MemoryConfig
from .documents import MemoryEntry
from .store import MemoryStore

EXCLUDED_DIRS = frozenset(
    {
        ".git", ".gradle", ".idea", ".kotlin", "build", "dist",
        "__pycache__", ".ai-memory", "shirowa-backup-v162", "venv", ".venv",
    }
)
BINARY_SUFFIXES = frozenset(
    {".zip", ".apk", ".jpg", ".jpeg", ".png", ".webp", ".gif", ".jar",
     ".jks", ".keystore", ".so", ".pdf", ".class", ".dex"}
)
KOTLIN_SYMBOL_RE = re.compile(
    r"^\s*(?:(?:private|public|internal|protected|abstract|override|open|data|"
    r"sealed|enum|companion|inline|suspend|lateinit|const)\s+)*"
    r"(class|object|interface|fun)\s+([A-Za-z_]\w*)",
    re.MULTILINE,
)
PYTHON_SYMBOL_RE = re.compile(r"^\s*(?:async\s+)?(?:def|class)\s+([A-Za-z_]\w*)", re.MULTILINE)
ACTIVITY_RE = re.compile(r"<activity[^>]*android:name=\"([^\"]+)\"", re.MULTILINE)
MAX_TREE_LINES = 80
MAX_SYMBOL_FILES = 30
MAX_GIT_LINES = 10


def scan_files(root: Path, max_files: int) -> list[Path]:
    """Return a bounded, sorted list of text-ish files relative to ``root``."""
    files: list[Path] = []
    for path in sorted(root.rglob("*")):
        if path.is_symlink() or not path.is_file():
            continue
        relative = path.relative_to(root)
        if any(part in EXCLUDED_DIRS or part.startswith(".") for part in relative.parts):
            continue
        if path.suffix.casefold() in BINARY_SUFFIXES:
            continue
        try:
            if path.stat().st_size > 2_000_000:
                continue
        except OSError:
            continue
        files.append(relative)
        if len(files) >= max_files:
            break
    return files


def _read(path: Path, limit: int = 60_000) -> str:
    try:
        return path.read_text(encoding="utf-8", errors="ignore")[:limit]
    except OSError:
        return ""


def collect_symbols(root: Path, files: list[Path]) -> list[tuple[str, list[str]]]:
    result: list[tuple[str, int, list[str]]] = []
    for relative in files:
        text = _read(root / relative)
        if not text:
            continue
        if relative.suffix == ".kt":
            names = [f"{match.group(1)} {match.group(2)}" for match in KOTLIN_SYMBOL_RE.finditer(text)]
        elif relative.suffix == ".py":
            names = [f"def {match.group(1)}" for match in PYTHON_SYMBOL_RE.finditer(text)]
        else:
            names = []
        if names:
            unique = list(dict.fromkeys(names))[:8]
            result.append((relative.as_posix(), len(unique), unique))
    result.sort(key=lambda item: (-item[1], item[0]))
    return [(name, symbols) for name, _, symbols in result[:MAX_SYMBOL_FILES]]


def collect_entry_points(root: Path, files: list[Path]) -> list[str]:
    points: list[str] = []
    manifest = root / "AndroidManifest.xml"
    if manifest.is_file():
        for name in ACTIVITY_RE.findall(_read(manifest))[:8]:
            points.append(f"`AndroidManifest.xml` — activity `{name}`")
    for relative in files:
        if relative.suffix not in {".kt", ".py"}:
            continue
        text = _read(root / relative)
        if re.search(r"^\s*(?:fun|def)\s+main\s*\(", text, re.MULTILINE):
            points.append(f"`{relative.as_posix()}` — main entry point")
        elif "__main__" in text and "if __name__" in text:
            points.append(f"`{relative.as_posix()}` — module entry point")
    return list(dict.fromkeys(points))[:12]


def _git(root: Path, *args: str) -> list[str]:
    try:
        completed = subprocess.run(
            ["git", "-C", str(root), *args],
            capture_output=True,
            text=True,
            timeout=8,
            check=False,
        )
        if completed.returncode != 0:
            return []
        return [line.rstrip() for line in completed.stdout.splitlines() if line.strip()][:MAX_GIT_LINES]
    except (OSError, subprocess.SubprocessError):
        return []


def render_map(root: Path, config: MemoryConfig) -> str:
    files = scan_files(root, config.map_max_files)
    symbols = collect_symbols(root, files)
    entry_points = collect_entry_points(root, files)
    history = _git(root, "log", "-5", "--date=short", "--pretty=format:%h %ad %s")
    diffstat = _git(root, "diff", "--stat", "HEAD~1..HEAD") or _git(
        root, "show", "--stat", "--oneline", "-1"
    )

    lines = [
        f"Root: `{root}`",
        f"Files scanned: {len(files)} (cap {config.map_max_files})",
        "",
        "## File tree",
        "",
        "```text",
    ]
    for relative in files[:MAX_TREE_LINES]:
        lines.append("  " * (len(relative.parts) - 1) + relative.name)
    if len(files) > MAX_TREE_LINES:
        lines.append(f"… {len(files) - MAX_TREE_LINES} more files")
    lines.extend(["```", "", "## Key symbols", ""])
    lines.extend(f"- `{name}` — {', '.join(symbols_list)}" for name, symbols_list in symbols)
    if not symbols:
        lines.append("- No recognized symbols in scanned files.")
    lines.extend(["", "## Entry points", ""])
    lines.extend(f"- {point}" for point in entry_points)
    if not entry_points:
        lines.append("- No declared entry points found.")
    lines.extend(["", "## Recent git history", ""])
    lines.extend(f"- {line}" for line in history)
    if not history:
        lines.append("- Not a Git repository or no commits.")
    lines.extend(["", "## Recent diffstat", "", "```text"])
    lines.extend(diffstat or ["No diff available."])
    lines.extend(["```", ""])
    return "\n".join(lines)


def refresh_map(
    store: MemoryStore,
    root: Path | str | None = None,
    force: bool = False,
) -> bool:
    """Regenerate CODEBASE_MAP.md if stale; return True when rewritten."""
    config = store.config
    project_root = Path(root).resolve() if root else config.directory.parent.resolve()
    path = store._path("CODEBASE_MAP.md")
    if path.is_file() and not force:
        try:
            meta, _ = frontmatter.split(path.read_text(encoding="utf-8"))
            generated = datetime.fromisoformat(str(meta.get("updated", "")).replace("Z", "+00:00"))
            age = (datetime.now(timezone.utc) - generated).total_seconds()
            if 0 <= age < config.map_max_age_seconds:
                return False
        except (OSError, ValueError, TypeError):
            pass

    body = render_map(project_root, config)
    generated_at = datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    entry = MemoryEntry(
        id="map-snapshot",
        kind="snapshot",
        title="Repository snapshot",
        body=body,
        tags=("generated", "codebase-map"),
        created=generated_at,
        updated=generated_at,
        source="codebase-map",
        file="CODEBASE_MAP.md",
    )
    store.replace_file("CODEBASE_MAP.md", [entry])
    return True
