#!/usr/bin/env python3
"""Offline simulation: can verbatim evidence quotes resolve repeated Gold surfaces?"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_contextual_mentions

CHUNK_ID = 'canonical-full'


def quote_for(canonical: str, start: int, end: int, text: str) -> str:
    occurrences = []
    cursor = 0
    while True:
        index = canonical.find(text, cursor)
        if index < 0:
            break
        occurrences.append((index, index + len(text)))
        cursor = index + 1
    previous_end = max((e for s, e in occurrences if e <= start), default=0)
    next_start = min((s for s, e in occurrences if s >= end), default=len(canonical))
    line_start = canonical.rfind('\n', 0, start) + 1
    line_end = canonical.find('\n', end)
    if line_end < 0:
        line_end = len(canonical)
    sentence_start = max(canonical.rfind('. ', 0, start) + 2, line_start)
    sentence_end = canonical.find('. ', end)
    if sentence_end < 0:
        sentence_end = line_end
    else:
        sentence_end += 1
    lefts = {0, previous_end, max(0, start - 30), max(0, start - 60),
             max(0, start - 120), line_start, sentence_start}
    rights = {len(canonical), next_start, min(len(canonical), end + 30),
              min(len(canonical), end + 60), min(len(canonical), end + 120),
              line_end, sentence_end}
    candidates = []
    for left in lefts:
        for right in rights:
            if left < start and right > end:
                quote = canonical[left:right]
                if quote.count(text) == 1 and canonical.count(quote) == 1:
                    candidates.append((len(quote), quote))
    if candidates:
        return min(candidates)[1]
    return canonical


def simulate(gold: dict, canonical: str, attribution: dict) -> dict:
    occurrences = [o for o in gold['occurrences'] if o['producerTrack'] == 'LEXICAL']
    mentions = []
    for occ in occurrences:
        start, end = occ['span']['start'], occ['span']['end']
        mentions.append(ModelMention(
            occ['surface'], occ['semanticType'], 1.0,
            quote_for(canonical, start, end, occ['surface'])))
    chunk = Chunk(CHUNK_ID, 0, len(canonical.encode('utf-16-le')) // 2)
    bound = bind_contextual_mentions(canonical, [chunk], CHUNK_ID, mentions)
    statuses = Counter(item.evidence_status.value for item in bound)
    all_rows = [{
        'occurrenceId': occ['occurrenceId'],
        'surface': occ['surface'],
        'type': occ['semanticType'],
        'goldStatus': occ['annotationStatus'],
        'span': [occ['span']['start'], occ['span']['end']],
        'status': item.evidence_status.value,
        'quote': item.evidence_quote,
        'canonicalStart': item.canonical_start,
        'canonicalEnd': item.canonical_end,
    } for occ, item in zip(occurrences, bound)]
    ambiguous_ids = {row['occurrenceId'] for row in attribution['rows']
                     if row['attribution'] == 'BINDER_AMBIGUOUS_CORRECT_TYPE'}
    ambiguous_rows = [row for row in all_rows if row['occurrenceId'] in ambiguous_ids]
    positive_rows = [row for row in all_rows if row['goldStatus'] != 'OUT_OF_SCOPE']
    return {
        'lexicalOccurrences': len(occurrences),
        'resolved': statuses['RESOLVED'],
        'ambiguous': statuses['AMBIGUOUS'],
        'quoteNotFound': statuses['QUOTE_NOT_FOUND'],
        'textNotInQuote': statuses['TEXT_NOT_IN_QUOTE'],
        'previouslyAmbiguousCount': len(ambiguous_ids),
        'previouslyAmbiguousResolved': sum(1 for row in ambiguous_rows
                                           if row['status'] == 'RESOLVED'),
        'positiveOccurrences': sum(1 for o in occurrences
                                   if o['annotationStatus'] != 'OUT_OF_SCOPE'),
        'positiveResolved': sum(1 for row in positive_rows if row['status'] == 'RESOLVED'),
        'rows': all_rows,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description='Simulate contextual evidence binding on Gold rev3')
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--canonical', type=Path, required=True)
    parser.add_argument('--attribution', type=Path, required=True)
    parser.add_argument('--out-json', type=Path, required=True)
    parser.add_argument('--out-md', type=Path, required=True)
    args = parser.parse_args(argv)
    gold = json.loads(args.gold.read_text())
    attribution = json.loads(args.attribution.read_text())
    result = simulate(gold, args.canonical.read_text(), attribution)
    result['goldDatasetDigest'] = gold['datasetDigest']
    result['providerCalls'] = 0
    args.out_json.write_text(json.dumps(result, indent=2, sort_keys=True) + '\n')
    lines = [
        '# Contextual Evidence-Binding Simulation',
        '',
        f"**Gold digest:** `{gold['datasetDigest']}`",
        '**Provider calls:** 0',
        '',
        'Quotes are derived from Gold spans for binder testing only. They are not model output.',
        '',
        '## Results',
        '',
        '| Metric | Value |',
        '|---|---:|',
        f"| Lexical occurrences | {result['lexicalOccurrences']} |",
        f"| Resolved | {result['resolved']} |",
        f"| Ambiguous | {result['ambiguous']} |",
        f"| Quote not found | {result['quoteNotFound']} |",
        f"| Text not in quote | {result['textNotInQuote']} |",
        f"| Previously ambiguous correct-type | {result['previouslyAmbiguousCount']} |",
        f"| Previously ambiguous now resolved | {result['previouslyAmbiguousResolved']} |",
        f"| Positive occurrences resolved | {result['positiveResolved']} / {result['positiveOccurrences']} |",
        '',
        '## Interpretation',
        '',
        'Verbatim evidence quotes give the deterministic binder a unique local context. '
        'This directly targets repeated-surface ambiguity without model-authored offsets, '
        'hashes, or identities. The simulation does not measure model quality.',
    ]
    args.out_md.write_text('\n'.join(lines) + '\n')
    print(json.dumps({k: result[k] for k in (
        'lexicalOccurrences', 'resolved', 'ambiguous', 'quoteNotFound',
        'textNotInQuote', 'previouslyAmbiguousCount', 'previouslyAmbiguousResolved',
        'positiveResolved', 'positiveOccurrences')}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
