#!/usr/bin/env python3
"""Stable Gold v2 occurrence identity; independent of model/provider/annotation generation."""
from __future__ import annotations

import hashlib
import re
import unicodedata

SEPARATOR = '\u001f'
PREFIX = 'gold2:occ:'
PATTERN = re.compile(r'^gold2:occ:[0-9a-f]{64}$')


def occurrence_id(source_document_id: str, source_format: str, source_digest: str,
                  source_version: str, canonical_digest: str, producer_track: str,
                  start: int, end: int, surface: str) -> str:
    key = SEPARATOR.join([
        'gold2-occurrence-v1',
        source_document_id,
        source_format,
        source_digest,
        source_version,
        canonical_digest,
        producer_track,
        str(start),
        str(end),
        unicodedata.normalize('NFC', surface),
    ])
    return PREFIX + hashlib.sha256(key.encode('utf-8')).hexdigest()


def is_valid_occurrence_id(value: str) -> bool:
    return bool(value and PATTERN.fullmatch(value))
