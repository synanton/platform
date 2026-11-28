#!/usr/bin/env python3
"""Reference V6-B stable mention identity helper (evaluation-only)."""
from __future__ import annotations

import hashlib
import re
import unicodedata

SEPARATOR = '\u001f'
PREFIX = 'v6b:mention:'
PATTERN = re.compile(r'^v6b:mention:[0-9a-f]{64}$')


def mention_id(tenant_id: str, document_id: str, version_id: str, source_digest: str,
               projection_digest: str, producer_track: str, start: int, end: int,
               surface: str) -> str:
    occurrence_key = SEPARATOR.join([
        'v6b-occurrence-v1',
        tenant_id,
        document_id,
        version_id,
        source_digest,
        projection_digest,
        producer_track,
        str(start),
        str(end),
        unicodedata.normalize('NFC', surface),
    ])
    return PREFIX + hashlib.sha256(occurrence_key.encode('utf-8')).hexdigest()


def is_valid_mention_id(value: str) -> bool:
    return bool(value and PATTERN.fullmatch(value))
