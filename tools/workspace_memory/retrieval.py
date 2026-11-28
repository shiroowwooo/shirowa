"""Hybrid retrieval over memory entries.

Lexical scoring is BM25-style TF-IDF. The semantic side uses a deterministic,
local hashed embedding (word features + character trigrams), so search works
offline with no model download. The ``EmbeddingProvider`` protocol allows a
real embedding backend to be substituted without changing callers.
"""

from __future__ import annotations

import hashlib
import math
import re
from collections import Counter
from dataclasses import dataclass
from typing import Iterable, Protocol, Sequence

from .documents import MemoryEntry

STOPWORDS = frozenset(
    {
        "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "in",
        "is", "it", "of", "on", "or", "that", "the", "this", "to", "was",
        "were", "with", "has", "have", "had", "its", "into", "our", "we",
    }
)
TOKEN_RE = re.compile(r"[a-z0-9_]{2,}")


def stem(token: str) -> str:
    for suffix in ("ing", "ed", "es", "s"):
        if len(token) > 5 and token.endswith(suffix):
            return token[: -len(suffix)]
    return token


def tokenize(text: str) -> list[str]:
    return [
        stem(token)
        for token in TOKEN_RE.findall(text.casefold())
        if token not in STOPWORDS
    ]


def char_trigrams(text: str, limit: int = 400) -> list[str]:
    normalized = re.sub(r"\s+", " ", text.casefold())[:limit]
    return [normalized[i : i + 3] for i in range(len(normalized) - 2)]


class EmbeddingProvider(Protocol):
    dimension: int

    def embed(self, text: str) -> list[float]: ...


class HashedEmbeddingProvider:
    """Signed feature hashing of tokens and trigrams into a unit vector.

    This is an approximation of semantic similarity, not a neural embedding.
    It is deterministic, private, and dependency-free; production users can
    inject any provider implementing :class:`EmbeddingProvider`.
    """

    def __init__(self, dimension: int = 96) -> None:
        if dimension < 16:
            raise ValueError("embedding dimension must be at least 16")
        self.dimension = dimension

    def embed(self, text: str) -> list[float]:
        vector = [0.0] * self.dimension
        features = [f"w:{token}" for token in tokenize(text)]
        features.extend(f"g:{gram}" for gram in char_trigrams(text))
        for feature in features:
            digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
            value = int.from_bytes(digest, "big")
            vector[value % self.dimension] += 1.0 if value & 1 else -1.0
        norm = math.sqrt(sum(component * component for component in vector))
        return [component / norm for component in vector] if norm else vector


def cosine(left: Sequence[float], right: Sequence[float]) -> float:
    if len(left) != len(right):
        return 0.0
    dot = sum(a * b for a, b in zip(left, right))
    left_norm = math.sqrt(sum(a * a for a in left))
    right_norm = math.sqrt(sum(b * b for b in right))
    return dot / (left_norm * right_norm) if left_norm and right_norm else 0.0


@dataclass(frozen=True)
class HybridResult:
    entry: MemoryEntry
    score: float
    lexical: float
    semantic: float
    index: int = 0


def hybrid_search(
    entries: Iterable[MemoryEntry],
    query: str,
    top_k: int = 5,
    embedding_dim: int = 96,
    provider: EmbeddingProvider | None = None,
) -> list[HybridResult]:
    """Rank entries by combined keyword and embedding similarity."""
    items = list(entries)
    if not items or top_k <= 0 or not query.strip():
        return []
    embedder = provider or HashedEmbeddingProvider(embedding_dim)
    documents = [f"{entry.title} {' '.join(entry.tags)} {entry.body}" for entry in items]
    doc_tokens = [tokenize(document) for document in documents]
    query_counts = Counter(tokenize(query))
    if not query_counts:
        return []

    document_frequency: Counter[str] = Counter()
    for tokens in doc_tokens:
        document_frequency.update(set(tokens))
    total = len(items)
    idf = {
        token: math.log(1 + total / (1 + count))
        for token, count in document_frequency.items()
    }

    lexical_scores: list[float] = []
    for tokens in doc_tokens:
        counts = Counter(tokens)
        lexical_scores.append(
            sum(counts[token] * idf.get(token, 0.0) * weight for token, weight in query_counts.items())
        )

    query_embedding = embedder.embed(query)
    document_embeddings = [embedder.embed(document) for document in documents]
    semantic_scores = [cosine(query_embedding, embedding) for embedding in document_embeddings]

    lexical_max = max(lexical_scores, default=0.0)
    semantic_max = max(semantic_scores, default=0.0)
    ranked: list[HybridResult] = []
    for index, (entry, lexical, semantic) in enumerate(
        zip(items, lexical_scores, semantic_scores)
    ):
        normalized_lexical = lexical / lexical_max if lexical_max > 0 else 0.0
        normalized_semantic = max(0.0, semantic) / semantic_max if semantic_max > 0 else 0.0
        score = 0.6 * normalized_lexical + 0.4 * normalized_semantic
        ranked.append(
            HybridResult(
                entry=entry,
                score=round(score, 6),
                lexical=round(normalized_lexical, 6),
                semantic=round(normalized_semantic, 6),
                index=index,
            )
        )

    ranked.sort(key=lambda result: (-result.score, result.entry.updated, result.entry.title))
    results: list[HybridResult] = []
    seen_fingerprints: set[str] = set()
    seen_embeddings: list[list[float]] = []
    for result in ranked:
        if result.entry.fingerprint in seen_fingerprints:
            continue
        if any(
            cosine(document_embeddings[result.index], other) > 0.985
            for other in seen_embeddings
        ):
            continue
        results.append(result)
        seen_fingerprints.add(result.entry.fingerprint)
        seen_embeddings.append(document_embeddings[result.index])
        if len(results) >= top_k:
            break
    return results
