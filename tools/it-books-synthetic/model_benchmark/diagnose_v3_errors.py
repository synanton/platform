#!/usr/bin/env python3
"""Offline four-part error attribution for the frozen Luna V3 run."""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parents[1] / 'knowledge-annotation'))
from analyze_semantic_run import attribute
from surface_policy import is_full_token_span, validate_exact_surface


def _context(text: str, start: int, end: int, radius: int = 100) -> str:
    left = max(0, start - radius)
    right = min(len(text), end + radius)
    return text[left:start] + '[' + text[start:end] + ']' + text[end:right]


def _spans_overlap(a, b):
    return not (a[1] <= b[0] or a[0] >= b[1])


def diagnose(run_dir: Path, gold_path: Path, canonical_path: Path) -> dict:
    run = json.loads((run_dir / 'postflight.json').read_text())
    gold = json.loads(gold_path.read_text())
    canonical = canonical_path.read_text()
    occurrences = [o for o in gold['occurrences'] if o['producerTrack'] == 'LEXICAL']
    att = attribute(occurrences, run['binder']['details'])
    details = run['binder']['details']
    gold_by_span = {(o['span']['start'], o['span']['end']): o for o in occurrences}

    omissions = []
    for row in att['rows']:
        if row['attribution'] == 'MODEL_OCCURRENCE_OMISSION':
            start, end = row['span']
            same = [d for d in details if d['text'].casefold() == row['surface'].casefold()]
            overlap = [d for d in details
                       if d.get('evidenceStatus') == 'RESOLVED'
                       and d.get('canonicalStart') is not None
                       and _spans_overlap((d['canonicalStart'], d['canonicalEnd']), (start, end))]
            omissions.append({
                **row,
                'context': _context(canonical, start, end),
                'lineNumber': canonical.count('\n', 0, start) + 1,
                'sameSurfaceModelMentions': [{
                    'text': d['text'], 'type': d['type'], 'status': d['evidenceStatus'],
                    'span': [d.get('canonicalStart'), d.get('canonicalEnd')],
                    'quote': d.get('quote', ''),
                } for d in same],
                'overlappingResolvedMentions': [{
                    'text': d['text'], 'type': d['type'],
                    'span': [d.get('canonicalStart'), d.get('canonicalEnd')],
                    'quote': d.get('quote', ''),
                } for d in overlap],
            })

    unmatched = []
    for d in details:
        if d.get('evidenceStatus') != 'RESOLVED' or d.get('canonicalStart') is None:
            continue
        span = (d['canonicalStart'], d['canonicalEnd'])
        if span in gold_by_span:
            continue
        overlapping = [o for o in occurrences if _spans_overlap(span, (o['span']['start'], o['span']['end']))]
        if overlapping:
            category = 'OVERLAPS_GOLD'
        elif not is_full_token_span(canonical, span[0], span[1]):
            category = 'NON_TOKEN_BOUNDARY'
        else:
            category = 'UNANNOTATED_FULL_TOKEN'
        unmatched.append({
            'text': d['text'], 'type': d['type'], 'span': list(span),
            'quote': d.get('quote', ''), 'category': category,
            'overlappingGold': [{
                'surface': o['surface'], 'type': o['semanticType'],
                'status': o['annotationStatus'],
                'span': [o['span']['start'], o['span']['end']],
            } for o in overlapping],
        })

    type_errors = []
    for row in att['rows']:
        if row['attribution'] != 'RESOLVED_WRONG_TYPE':
            continue
        start, end = row['span']
        type_errors.append({
            **row,
            'context': _context(canonical, start, end),
            'modelTypes': row['modelTypes'],
        })

    evidence_failures = []
    for d in details:
        status = d.get('evidenceStatus')
        if status not in ('AMBIGUOUS', 'TEXT_NOT_IN_QUOTE'):
            continue
        category = 'OTHER'
        if status == 'TEXT_NOT_IN_QUOTE':
            if d['text'].casefold() in d.get('quote', '').casefold():
                category = 'CASE_MISMATCH'
        elif status == 'AMBIGUOUS' and 'quote occurs more than once' in d.get('reason', ''):
            category = 'REPEATED_QUOTE'
        evidence_failures.append({
            'text': d['text'], 'type': d['type'], 'quote': d.get('quote', ''),
            'status': status, 'category': category, 'reason': d.get('reason', ''),
        })

    return {
        'goldDatasetDigest': gold['datasetDigest'],
        'run': str(run_dir),
        'providerCalls': 0,
        'summary': {
            'additionalOccurrenceOmissions': len(omissions),
            'unmatchedResolvedCandidates': len(unmatched),
            'unmatchedCategories': dict(Counter(item['category'] for item in unmatched)),
            'typeErrors': len(type_errors),
            'evidenceFailures': len(evidence_failures),
            'evidenceFailureCategories': dict(Counter(item['category'] for item in evidence_failures)),
        },
        'occurrenceOmissions': omissions,
        'unmatchedCandidates': unmatched,
        'typeErrors': type_errors,
        'evidenceFailures': evidence_failures,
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
    s = result['summary']
    lines = [
        '# Luna V3 Four-Part Error Attribution', '',
        f"**Gold digest:** `{result['goldDatasetDigest']}`",
        f"**Run:** `{result['run']}`",
        '**Provider calls for this analysis:** 0', '',
        '## Summary', '', '| Metric | Value |', '|---|---:|',
        f"| Additional-occurrence omissions | {s['additionalOccurrenceOmissions']} |",
        f"| Unmatched resolved candidates | {s['unmatchedResolvedCandidates']} |",
        f"| Unmatched categories | {s['unmatchedCategories']} |",
        f"| Type errors | {s['typeErrors']} |",
        f"| Evidence failures | {s['evidenceFailures']} |",
        f"| Evidence failure categories | {s['evidenceFailureCategories']} |",
        '', '## 1. Occurrence omissions', '',
        '| Surface | Type | Span | Line | Same-surface elsewhere | Overlapping resolved | Context |',
        '|---|---|---|---:|---|---|---|',
    ]
    for item in result['occurrenceOmissions']:
        same = 'yes' if item['sameSurfaceModelMentions'] else 'no'
        overlap = 'yes' if item['overlappingResolvedMentions'] else 'no'
        ctx = item['context'].replace('\n', '\\n').replace('|', '\\|')
        lines.append(f"| `{item['surface']}` | {item['semanticType']} | {item['span'][0]}–{item['span'][1]} | "
                     f"{item['lineNumber']} | {same} | {overlap} | {ctx} |")
    lines += ['', '## 2. Unmatched resolved candidates', '',
              'These are unscored against the limited Gold inventory, not confirmed false positives.',
              '', '| Text | Type | Span | Category | Overlapping Gold |',
              '|---|---|---|---|---|']
    for item in result['unmatchedCandidates']:
        overlap = '; '.join(f"{o['surface']}[{o['status']}]" for o in item['overlappingGold']) or '—'
        lines.append(f"| `{item['text']}` | {item['type']} | {item['span'][0]}–{item['span'][1]} | "
                     f"{item['category']} | {overlap} |")
    lines += ['', '## 3. Type errors', '',
              '| Surface | Gold type | Model types | Span | Context |',
              '|---|---|---|---|---|']
    for item in result['typeErrors']:
        ctx = item['context'].replace('\n', '\\n').replace('|', '\\|')
        lines.append(f"| `{item['surface']}` | {item['semanticType']} | {', '.join(item['modelTypes'])} | "
                     f"{item['span'][0]}–{item['span'][1]} | {ctx} |")
    lines += ['', '## 4. Evidence failures', '',
              '| Text | Type | Status | Category | Quote | Reason |',
              '|---|---|---|---|---|---|']
    for item in result['evidenceFailures']:
        quote = item['quote'].replace('\n', '\\n').replace('|', '\\|')
        lines.append(f"| `{item['text']}` | {item['type']} | {item['status']} | {item['category']} | "
                     f"{quote} | {item['reason']} |")
    lines += ['', 'This analysis reads frozen artifacts only; no provider calls and no Gold changes.']
    args.out_md.write_text('\n'.join(lines) + '\n')
    print(json.dumps(result['summary'], indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
