#!/usr/bin/env python3
"""Exact-surface and combined-expression policy helpers for Gold v2 review.

Token boundary policy (v1):
- Word characters are Unicode letters, numbers, and underscore.
- Whitespace, punctuation, parentheses, hyphens, quotes, brackets, slashes, and
  Markdown emphasis markers are boundaries.
- Hyphens are boundaries, so `node` in `node-a` is a full token under this policy.
- No Unicode normalization is applied; code points must match exactly.
"""

from __future__ import annotations

POLICY_VERSION = 'gold-v2-exact-surface-v1'


def _word_char(char: str) -> bool:
    return char.isalnum() or char == '_'


def is_full_token_span(canonical: str, start: int, end: int) -> bool:
    if start < 0 or end <= start or end > len(canonical):
        return False
    left = canonical[start - 1] if start > 0 else ' '
    right = canonical[end] if end < len(canonical) else ' '
    return not _word_char(left) and not _word_char(right)


def validate_exact_surface(canonical: str, start: int, end: int, surface: str) -> list[str]:
    errors = []
    if start < 0 or end <= start or end > len(canonical):
        return ['invalid half-open span']
    if canonical[start:end] != surface:
        errors.append('canonical slice does not equal exact surface')
    if not is_full_token_span(canonical, start, end):
        errors.append('surface span is not a full source token')
    return errors


def find_overlapping_positive(occurrences: list[dict]) -> list[tuple[str, str]]:
    positive = [o for o in occurrences
                if o.get('producerTrack') == 'LEXICAL'
                and o.get('annotationStatus') == 'POSITIVE']
    conflicts = []
    for index, first in enumerate(positive):
        for second in positive[index + 1:]:
            a, b = first['span'], second['span']
            if not (a['end'] <= b['start'] or a['start'] >= b['end']):
                conflicts.append((first['occurrenceId'], second['occurrenceId']))
    return conflicts
