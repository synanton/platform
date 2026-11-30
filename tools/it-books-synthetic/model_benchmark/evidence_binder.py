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
    QUOTE_NOT_FOUND = 'QUOTE_NOT_FOUND'
    TEXT_NOT_IN_QUOTE = 'TEXT_NOT_IN_QUOTE'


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
    evidence_quote: str | None = None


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
    evidence_quote: str | None = None
    quote_span: tuple[int, int] | None = None
    quote_candidate_spans: list[tuple[int, int]] = field(default_factory=list)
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


def bind_contextual_mentions(canonical: str, chunks: list[Chunk], chunk_id: str,
                             mentions: list[ModelMention]) -> list[BoundMention]:
    """Bind mentions using verbatim evidence quotes, without model-authored offsets."""
    by_id = {chunk.chunk_id: chunk for chunk in chunks}
    chunk = by_id.get(chunk_id)
    if chunk is None or chunk.start < 0 or chunk.end < chunk.start or \
            chunk.end > _utf16_units(canonical):
        return [BoundMention(chunk_id, mention.text, mention.type,
                             EvidenceStatus.INVALID_CHUNK,
                             confidence=mention.confidence,
                             evidence_quote=mention.evidence_quote,
                             reason='unknown or invalid chunk reference')
                for mention in mentions]

    bound = []
    for mention in mentions:
        quote = mention.evidence_quote
        if not quote:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.QUOTE_NOT_FOUND,
                confidence=mention.confidence, evidence_quote=quote,
                reason='evidence_quote is required'))
            continue
        quote_spans = _find_utf16(canonical, quote, chunk.start, chunk.end)
        if not quote_spans:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.QUOTE_NOT_FOUND,
                confidence=mention.confidence, evidence_quote=quote,
                reason='evidence_quote not present in referenced chunk'))
            continue
        if len(quote_spans) > 1:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.AMBIGUOUS,
                confidence=mention.confidence, evidence_quote=quote,
                quote_candidate_spans=quote_spans,
                reason='evidence_quote occurs more than once in the referenced chunk'))
            continue
        quote_start, quote_end = quote_spans[0]
        target_spans = _find_utf16(canonical, mention.text, quote_start, quote_end)
        if not target_spans:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.TEXT_NOT_IN_QUOTE,
                confidence=mention.confidence, evidence_quote=quote,
                quote_span=(quote_start, quote_end),
                reason='target text does not occur inside evidence_quote'))
            continue
        if len(target_spans) > 1:
            bound.append(BoundMention(
                chunk_id, mention.text, mention.type, EvidenceStatus.AMBIGUOUS,
                confidence=mention.confidence, evidence_quote=quote,
                quote_span=(quote_start, quote_end), candidate_spans=target_spans,
                reason='target text occurs more than once inside evidence_quote'))
            continue
        start, end = target_spans[0]
        bound.append(BoundMention(
            chunk_id, mention.text, mention.type, EvidenceStatus.RESOLVED,
            confidence=mention.confidence, evidence_quote=quote,
            quote_span=(quote_start, quote_end),
            canonical_start=start, canonical_end=end))
    return bound
