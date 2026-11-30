#!/usr/bin/env python3
"""Offline diagnosis of surface-level deduplication vs occurrence-complete output."""
from __future__ import annotations

import json
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from evidence_binder import EvidenceStatus, bind_contextual_mentions
from synthetic_occurrence_fixture import (
    CHUNK, CHUNK_ID, TEXT, gold_occurrences, invalid_quote_mentions,
    occurrence_complete_mentions, representative_mentions,
)


def evaluate_variant(name, mentions):
    gold = gold_occurrences()
    gold_by_span = {(o['span']['start'], o['span']['end']): o for o in gold}
    bound = bind_contextual_mentions(TEXT, [CHUNK], CHUNK_ID, mentions)
    statuses = Counter(item.evidence_status.value for item in bound)
    resolved = [item for item in bound if item.evidence_status is EvidenceStatus.RESOLVED]
    correct = []
    types_correct = 0
    false_positives = 0
    for item in resolved:
        occ = gold_by_span.get((item.canonical_start, item.canonical_end))
        if occ is None:
            false_positives += 1
        else:
            if item.type == occ['semanticType']:
                types_correct += 1
            if item.type == occ['semanticType']:
                correct.append(occ)
    gold_positives = len(gold)
    positive_by_surface = {}
    for occ in gold:
        positive_by_surface.setdefault(occ['surface'], []).append(occ)
    additional = [occ for surface, group in positive_by_surface.items()
                  if len(group) > 1 for occ in group[1:]]
    correct_ids = {occ['occurrenceId'] for occ in correct}
    additional_correct = sum(1 for occ in additional if occ['occurrenceId'] in correct_ids)
    return {
        'variant': name,
        'returned': len(mentions),
        'resolved': len(resolved),
        'candidateRecall': len(correct) / gold_positives if gold_positives else 0.0,
        'additionalOccurrenceRecall': additional_correct / len(additional) if additional else 0.0,
        'typeAccuracyOnResolved': types_correct / len(resolved) if resolved else 0.0,
        'evidenceResolutionRate': len(resolved) / len(mentions) if mentions else 0.0,
        'falsePositives': false_positives,
        'statuses': dict(statuses),
        'additionalOccurrences': len(additional),
        'goldOccurrences': gold_positives,
    }


def run():
    variants = {
        'representative_only': representative_mentions(),
        'occurrence_complete': occurrence_complete_mentions(),
        'invalid_quote': invalid_quote_mentions(),
    }
    results = {name: evaluate_variant(name, mentions) for name, mentions in variants.items()}
    return {'fixtureOccurrences': len(gold_occurrences()), 'variants': results}


def main(argv=None):
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--json', type=Path)
    parser.add_argument('--md', type=Path)
    args = parser.parse_args(argv)
    result = run()
    if args.json:
        args.json.write_text(json.dumps(result, indent=2, sort_keys=True) + '\n')
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
