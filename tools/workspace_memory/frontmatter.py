"""Minimal, dependency-free YAML frontmatter reader/writer.

Only the flat scalar/list subset used by this tool is supported. Keeping the
format small makes the files trivially readable and editable by hand.
"""

from __future__ import annotations

from typing import Any

SCHEMA = "shirowa-workspace-memory/1"
DELIMITER = "---"


def parse_value(raw: str) -> Any:
    value = raw.strip()
    if value.startswith("[") and value.endswith("]"):
        return tuple(part.strip() for part in value[1:-1].split(",") if part.strip())
    if value.isdigit():
        return int(value)
    return value


def format_value(value: Any) -> str:
    if isinstance(value, (tuple, list)):
        return ", ".join(str(part) for part in value)
    return str(value)


def split(text: str) -> tuple[dict[str, Any], str]:
    """Split a document into its frontmatter mapping and Markdown body."""
    lines = text.splitlines()
    if not lines or lines[0].strip() != DELIMITER:
        return {}, text
    for index in range(1, len(lines)):
        if lines[index].strip() == DELIMITER:
            meta: dict[str, Any] = {}
            for line in lines[1:index]:
                if ":" not in line:
                    continue
                key, raw = line.split(":", 1)
                meta[key.strip()] = parse_value(raw)
            return meta, "\n".join(lines[index + 1 :])
    return {}, text


def render(meta: dict[str, Any], body: str) -> str:
    lines = [DELIMITER]
    lines.extend(f"{key}: {format_value(value)}" for key, value in meta.items())
    lines.append(DELIMITER)
    return "\n".join(lines) + "\n\n" + body.strip() + "\n"
