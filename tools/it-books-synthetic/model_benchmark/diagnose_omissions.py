#!/usr/bin/env python3
"""Offline context diagnosis for remaining Gold lexical omissions."""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from analyze_semantic_run import attribute


def _context(text: str, start: int, end: int, radius: int = 100) -> str:
    left = max(0, start - radius)
    right = min(len(text), end + radius)
    return text[left:start] + '[' + text[start:end] + ']' + text[end:right]


def diagnose(run_dir: Path, gold_path: Path, canonical_path: Path) -> dict:
    run = json.loads((run_dir / 'postflight.json').read_text())
    gold = json.loads(gold_path.read_text())
    canonical = canonical_path.read_text()
    occurrences = [o for o in gold['occurrences'] if o['producerTrack'] == 'LEXICAL']
    attribution = attribute(occurrences, run['binder']['details'])
    details = run['binder']['details']
    rows = []
    for row in attribution['rows']:
        if row['attribution'] not in ('MODEL_OCCURRENCE_OMISSION', 'MODEL_OMISSION',
                                      'RESOLVED_WRONG_TYPE',
                                      'SURFACE_VARIANT_NOT_BOUND'):
            continue
        start, end = row['span']
        same_surface = [
            d for d in details if d['text'].casefold() == row['surface'].casefold()]
        overlapping = [
            d for d in details
            if d.get('evidenceStatus') == 'RESOLVED'
            and d.get('canonicalStart') is not None
            and not (d['canonicalEnd'] <= start or d['canonicalStart'] >= end)]
        rows.append({
            **row,
            'context': _context(canonical, start, end),
            'lineNumber': canonical.count('\n', 0, start) + 1,
            'sameSurfaceModelMentions': [{
                'text': d['text'], 'type': d['type'],
                'status': d['evidenceStatus'],
                'span': [d.get('canonicalStart'), d.get('canonicalEnd')],
                'quote': d.get('quote', ''),
            } for d in same_surface],
            'overlappingResolvedModelMentions': [{
                'text': d['text'], 'type': d['type'],
                'span': [d.get('canonicalStart'), d.get('canonicalEnd')],
                'quote': d.get('quote', ''),
            } for d in overlapping],
        })
    return {
        'goldDatasetDigest': gold['datasetDigest'],
        'run': str(run_dir),
        'providerCalls': 0,
        'omissionCount': len(rows),
        'attributionCounts': dict(Counter(row['attribution'] for row in rows)),
        'surfaceCounts': dict(Counter(row['surface'] for row in rows)),
        'sameSurfaceElsewhere': sum(1 for row in rows if row['sameSurfaceModelMentions']),
        'overlapAvailable': sum(1 for row in rows if row['overlappingResolvedModelMentions']),
        'rows': rows,
    }


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument('--run', type=Path, required=True)
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--canonical', type=Path, required=True)
    parser.add_argument('--out-json', type=Path, required=True)
    parser.add_argument('--out-md', type=Path, required=True)
    args = parser.parse_args(argv)
    result = diagnose(args.run, args.gold, args.canonical)
    args.out_json.write_text(json.dumps(result, indent=2, sort_keys=True) + '\n')
    lines = [
        '# Remaining Luna Occurrence Omissions', '',
        f"**Gold digest:** `{result['goldDatasetDigest']}`",
        f"**Run:** `{result['run']}`",
        '**Provider calls for this analysis:** 0', '',
        '## Summary', '',
        '| Metric | Value |', '|---|---:|',
        f"| Omissions/diagnostic rows | {result['omissionCount']} |",
        f"| Attribution counts | {result['attributionCounts']} |",
        f"| Same surface returned elsewhere | {result['sameSurfaceElsewhere']} |",
        f"| Resolved overlapping mention available | {result['overlapAvailable']} |",
        '', '## Detail', '',
        '| Surface | Gold type | Span | Line | Attribution | Context | Same-surface model mentions | Overlapping resolved mentions |',
        '|---|---|---|---:|---|---|---|---|',
    ]
    for row in result['rows']:
        same = '; '.join(f"{d['text']}@{d['span']}({d['status']})"
                         for d in row['sameSurfaceModelMentions']) or '—'
        overlap = '; '.join(f"{d['text']}@{d['span']}" for d in row['overlappingResolvedModelMentions']) or '—'
        context = row['context'].replace('\n', '\\n').replace('|', '\\|')
        lines.append(f"| `{row['surface']}` | {row['semanticType']} | {row['span'][0]}–{row['span'][1]} | "
                     f"{row['lineNumber']} | {row['attribution']} | {context} | {same} | {overlap} |")
    args.out_md.write_text('\n'.join(lines) + '\n')
    print(json.dumps({k: result[k] for k in (
        'omissionCount', 'attributionCounts', 'surfaceCounts',
        'sameSurfaceElsewhere', 'overlapAvailable')}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
