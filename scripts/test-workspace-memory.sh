#!/usr/bin/env bash
# Syntax check and smoke-test the standalone workspace memory tool.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

python3 -m compileall -q tools scripts/tests/test_workspace_memory.py
python3 -m unittest discover -s scripts/tests -p 'test_workspace_memory.py' -v
