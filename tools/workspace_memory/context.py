"""Budgeted context assembly for prompt injection by an external agent."""

from __future__ import annotations

import re

from .retrieval import HybridResult


def build_context(
    results: list[HybridResult],
    max_chars: int = 2200,
    max_entry_chars: int = 700,
    top_k: int = 5,
) -> str:
    """Render retrieved memory as a bounded Markdown block.

    Entries are added one at a time and the whole block is checked against the
    character budget, so the result never overflows the configured context.
    """
    if not results or max_chars <= 0 or top_k <= 0:
        return ""
    header = "# Retrieved workspace memory\n"
    parts = [header]
    for result in results[:top_k]:
        entry = result.entry
        prefix = (
            f"## [{entry.kind}] {entry.title} · {entry.id} · score {result.score:.2f}\n"
        )
        # Reserve one character for the blank line inserted by the join below.
        remaining = max_chars - len("\n".join(parts)) - 1 - len(prefix)
        if remaining < 24:
            break
        body = re.sub(r"\s+", " ", entry.body).strip()
        allowance = min(max_entry_chars, remaining)
        if len(body) > allowance:
            body = body[: max(0, allowance - 2)].rstrip() + " …"
        block = prefix + body
        candidate = "\n".join(parts + [block])
        if len(candidate) > max_chars:
            break
        parts.append(block)
    if len(parts) == 1:
        return header[:max_chars]
    return "\n".join(parts).rstrip()
