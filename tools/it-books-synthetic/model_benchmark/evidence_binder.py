#!/usr/bin/env python3
"""Deterministic evidence binder for model-facing lexical mentions.

The model supplies a chunk reference plus exact text and semantic type. This
module owns occurrence resolution, canonical UTF-16 offsets, and evidence status.
It never guesses when a text occurs more than once in a chunk.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum


class EvidenceStatus(str, Enum):
    RESOLVED = 'RESOLVED'
    AMBIGUOUS = 'AMBIGUOUS'
    NOT_FOUND = 'NOT_FOUND'
    INVALID_CHUNK = 'INVALID_CHUNK'


@dataclass(frozen=True)
class Chunk:
    chunk_id: str
    start: int
    end: int


@dataclass(frozen=True)
class ModelMention:
    text: str
    type: str
    confidence: float | None = None


@dataclass
class BoundMention:
    chunk_id: str
    text: str
    type: str
    evidence_status: EvidenceStatus
    confidence: float | None = None
    canonical_start: int | None = None
    canonical_end: int | None = None
    candidate_spans: list[tuple[int, int]] = field(default_factory=list)
    reason: str = ''


def _utf16_units(value: str) -> int:
    return len(value.encode('utf-16-le')) // 2


def _find_utf16(haystack: str, needle: str, start: int, end: int) -> list[tuple[int, int]]:
    """Find UTF-16 half-open offsets of needle inside haystack[start:end]."""
    encoded = haystack.encode('utf-16-le')
    needle_bytes = needle.encode('utf-16-le')
    window_start = start * 2
    window_end = end * 2
    if window_start < 0 or window_end > len(encoded) or window_end < window_start:
        return []
    window = encoded[window_start:window_end]
    spans = []
    cursor = 0
    while True:
        index = window.find(needle_bytes, cursor)
        if index < 0:
            break
        if index % 2 != 0:
            cursor = index + 1
            continue
        absolute_start = start + index // 2
        absolute_end = absolute_start + _utf16_units(needle)
        spans.append((absolute_start, absolute_end))
        cursor = index + 2
    return spans


def bind_mentions(canonical: str, chunks: list[Chunk], chunk_id: str,
                  mentions: list[ModelMention]) -> list[BoundMention]:
    by_id = {chunk.chunk_id: chunk for chunk in chunks}
    chunk = by_id.get(chunk_id)
    if chunk is None or chunk.start < 0 or chunk.end < chunk.start or \
            chunk.end > _utf16_units(canonical):
        return [BoundMention(chunk_id, mention.text, mention.type,
                             EvidenceStatus.INVALID_CHUNK,
                             confidence=mention.confidence,
                             reason='unknown or invalid chunk reference')
                for mention in mentions]

    bound = []
    for mention in mentions:
        spans = _find_utf16(canonical, mention.text, chunk.start, chunk.end)
        if not spans:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.NOT_FOUND,
                confidence=mention.confidence,
                reason='text not present in referenced chunk'))
        elif len(spans) == 1:
            start, end = spans[0]
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.RESOLVED,
                confidence=mention.confidence,
                canonical_start=start, canonical_end=end))
        else:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.AMBIGUOUS,
                confidence=mention.confidence,
                candidate_spans=spans,
                reason='text occurs more than once in the referenced chunk'))
    return bound
