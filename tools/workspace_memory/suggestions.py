"""Proactive, deterministic next-step suggestions grounded in memory + repo map."""

from __future__ import annotations

import re

from .retrieval import tokenize
from .store import MemoryStore

BUG_RE = re.compile(r"bug|fix|crash|regress|fail|broken|error", re.IGNORECASE)
EDGE_RE = re.compile(r"parse|import|download|decode|archive|cache|sync|extract", re.IGNORECASE)
REFACTOR_RE = re.compile(r"refactor|cleanup|clean up|duplicate|simplify", re.IGNORECASE)
MAP_PATH_RE = re.compile(r"^- `([^`]+)`", re.MULTILINE)


def _map_paths(store: MemoryStore, limit: int = 16) -> list[str]:
    entries = store.read(file="CODEBASE_MAP.md")
    if not entries:
        return []
    return MAP_PATH_RE.findall(entries[0].body)[:limit]


def suggest_next_steps(
    store: MemoryStore,
    task: str,
    max_suggestions: int = 3,
) -> list[dict[str, str]]:
    """Return 2–3 actionable follow-ups; deterministic and offline."""
    count = max(1, min(3, int(max_suggestions)))
    task_tokens = set(tokenize(task))
    paths = _map_paths(store)
    candidates: list[dict[str, str]] = []
    titles: set[str] = set()

    def add(title: str, why: str, action: str) -> None:
        if title in titles:
            return
        titles.add(title)
        candidates.append({"title": title, "why": why, "action": action})

    related = [path for path in paths if task_tokens & set(tokenize(path))][:3]
    if related:
        others = ", ".join(f"`{path}`" for path in related[1:]) or "the same package"
        add(
            "Inspect related files",
            f"The current task names symbols/files present in {len(related)} mapped source file(s).",
            f"Read `{related[0]}` first, then {others}, and check for shared helpers.",
        )

    if BUG_RE.search(task):
        if not any("test" in path.casefold() for path in related):
            add(
                "Add a regression test",
                "A bug/fix task has no matching test file in the current context.",
                "Add a bounded smoke test under `scripts/tests/` that reproduces the failure before changing behavior.",
            )
        add(
            "Cover edge cases",
            "Fixes often fail on malformed or boundary inputs.",
            "Test empty input, maximum-size input, and one interrupted/retried path for the changed code.",
        )
    elif EDGE_RE.search(task):
        add(
            "Cover edge cases",
            "The task touches parsing, import, download, or caching code.",
            "Add cases for malformed input, size caps, and partial failure cleanup.",
        )

    if REFACTOR_RE.search(task) and any("backup" in path.casefold() for path in paths):
        add(
            "Consolidate duplicated helpers",
            "The repository map shows parallel backup/source directories with overlapping files.",
            "Compare duplicated helpers, keep one implementation, and update callers plus smoke tests.",
        )

    decisions = store.read(file="DECISIONS.md")
    if decisions and len(candidates) < count:
        decision = decisions[0]
        add(
            "Validate against recorded decisions",
            "A tracked technical decision may constrain this change.",
            f"Check decision “{decision.title}” before implementing, then update it if the choice changed.",
        )

    if len(candidates) < count:
        add(
            "Model the current state in memory",
            "No concrete rule fired for this task, so the next step is to ground the agent.",
            "Run `python3 -m tools.workspace_memory map --refresh`, then `reflect` with explicit [fact] or [decision] lines.",
        )
    if len(candidates) < 2:
        add(
            "Record the outcome",
            "Every task should leave durable context for the next session.",
            "Append a compressed summary with `reflect --session` when the task is complete.",
        )
    return candidates[:count]
