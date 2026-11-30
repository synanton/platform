"""Synthetic occurrence-enumeration fixture for #1042."""
from __future__ import annotations

from evidence_binder import Chunk, ModelMention
from simulate_contextual_binding import quote_for

TEXT = (
    '# RPC primer\n\n'
    'RPC appears in prose. Remote Procedure Call (RPC) is a combined expression. '
    'A later RPC is independent.\n\n'
    'A node sends a message to another node. The receiving node processes the message.\n\n'
    '| Node | Meaning |\n'
    '| Fault tolerance | Continued service |\n\n'
    'Café RPC.\n'
)
CHUNK_ID = 'synthetic-full'
CHUNK = Chunk(CHUNK_ID, 0, len(TEXT.encode('utf-16-le')) // 2)

_GOLD_SPECS = [
    ('Remote Procedure Call (RPC)', 'Concept', 'Remote Procedure Call (RPC) is a combined expression'),
    ('RPC', 'Concept', 'RPC appears in prose'),
    ('RPC', 'Concept', 'A later RPC is independent'),
    ('RPC', 'Concept', 'Café RPC'),
    ('node', 'Concept', 'A node sends a message'),
    ('node', 'Concept', 'another node'),
    ('node', 'Concept', 'receiving node'),
    ('Node', 'Concept', '| Node |'),
    ('message', 'Concept', 'a message'),
    ('message', 'Concept', 'the message'),
    ('Fault tolerance', 'Concept', '| Fault tolerance |'),
]


def _span(surface: str, marker: str):
    index = TEXT.index(marker)
    start = index + marker.index(surface)
    return start, start + len(surface)


def gold_occurrences() -> list[dict]:
    occurrences = []
    for index, (surface, semantic_type, marker) in enumerate(_GOLD_SPECS, 1):
        start, end = _span(surface, marker)
        occurrences.append({
            'occurrenceId': f'syn:occ:{index:03d}',
            'surface': surface,
            'semanticType': semantic_type,
            'span': {'start': start, 'end': end},
            'marker': marker,
        })
    return occurrences


def mention_for(occ: dict) -> ModelMention:
    quote = quote_for(TEXT, occ['span']['start'], occ['span']['end'], occ['surface'])
    return ModelMention(occ['surface'], occ['semanticType'], 1.0, quote)


def representative_mentions() -> list[ModelMention]:
    """A surface-level output: one representative mention per surface."""
    seen = set()
    mentions = []
    for occ in gold_occurrences():
        key = (occ['surface'], occ['semanticType'])
        if key in seen:
            continue
        seen.add(key)
        mentions.append(mention_for(occ))
    return mentions


def occurrence_complete_mentions() -> list[ModelMention]:
    return [mention_for(occ) for occ in gold_occurrences()]


def invalid_quote_mentions() -> list[ModelMention]:
    return [ModelMention('RPC', 'Concept', 0.9, 'quote not present in the source')]
