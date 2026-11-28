"""Local-first workspace memory engine and MCP bridge.

This package is intentionally standalone: it has no Android or LLM SDK
dependency and can be used by any agent/client that speaks MCP or imports the
Python API directly.
"""

from .config import MemoryConfig
from .store import MemoryStore
from .retrieval import HybridResult, hybrid_search
from .context import build_context
from .reflection import ReflectionResult, reflect
from .codebase_map import refresh_map
from .suggestions import suggest_next_steps

__version__ = "1.0.0"

__all__ = [
    "MemoryConfig",
    "MemoryStore",
    "HybridResult",
    "hybrid_search",
    "build_context",
    "ReflectionResult",
    "reflect",
    "refresh_map",
    "suggest_next_steps",
    "__version__",
]
