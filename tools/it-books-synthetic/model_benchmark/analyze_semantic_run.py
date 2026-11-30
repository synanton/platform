#!/usr/bin/env python3
"""Offline attribution of a semantic-only run against Gold v2 lexical occurrences."""
from __future__ import annotations

import argparse
import json
from collections import Counter
from pathlib import Path

ATTRIBUTIONS = (
    'RESOLVED_CORRECT',
    'RESOLVED_WRONG_TYPE',
    'BINDER_AMBIGUOUS_CORRECT_TYPE',
    'BINDER_AMBIGUOUS_WRONG_TYPE',
    'MODEL_OMISSION',
    'MODEL_OCCURRENCE_OMISSION',
    'SURFACE_NOT_FOUND',
    'SURFACE_VARIANT_NOT_BOUND',
    'OUT_OF_SCOPE_GOLD',
)

FAMILY = {
    'RESOLVED_CORRECT': 'RESOLVED_CORRECT',
    'RESOLVED_WRONG_TYPE': 'TYPE_ERROR',
    'BINDER_AMBIGUOUS_CORRECT_TYPE': 'BINDER_AMBIGUITY',
    'BINDER_AMBIGUOUS_WRONG_TYPE': 'TYPE_ERROR',
    'MODEL_OMISSION': 'MODEL_OMISSION',
    'MODEL_OCCURRENCE_OMISSION': 'MODEL_OMISSION',
    'SURFACE_NOT_FOUND': 'SURFACE_VARIANT',
    'SURFACE_VARIANT_NOT_BOUND': 'SURFACE_VARIANT',
    'OUT_OF_SCOPE_GOLD': 'OUT_OF_SCOPE',
}


def _span(occ):
    return (occ['span']['start'], occ['span']['end'])


def attribute(gold_occurrences: list[dict], binder_details: list[dict]) -> dict:
    details_by_surface = {}
    for detail in binder_details:
        details_by_surface.setdefault(detail['text'].casefold(), []).append(detail)

    rows = []
    counts = Counter()
    families = Counter()
    for occ in gold_occurrences:
        surface = occ['surface']
        gold_span = _span(occ)
        gold_type = occ['semanticType']
        gold_status = occ['annotationStatus']
        matches = details_by_surface.get(surface.casefold(), [])
        if gold_status == 'OUT_OF_SCOPE':
            attribution = 'OUT_OF_SCOPE_GOLD'
        elif not matches:
            attribution = 'MODEL_OMISSION'
        else:
            covers = []
            for detail in matches:
                if detail['evidenceStatus'] == 'RESOLVED' and \
                        (detail.get('canonicalStart'), detail.get('canonicalEnd')) == gold_span:
                    covers.append(detail)
                elif detail['evidenceStatus'] == 'AMBIGUOUS' and \
                        list(gold_span) in [list(span) for span in detail.get('candidateSpans', [])]:
                    covers.append(detail)
            if covers:
                if any(detail['type'] == gold_type for detail in covers):
                    attribution = ('RESOLVED_CORRECT'
                                   if any(d['evidenceStatus'] == 'RESOLVED' for d in covers)
                                   else 'BINDER_AMBIGUOUS_CORRECT_TYPE')
                else:
                    attribution = ('RESOLVED_WRONG_TYPE'
                                   if any(d['evidenceStatus'] == 'RESOLVED' for d in covers)
                                   else 'BINDER_AMBIGUOUS_WRONG_TYPE')
            elif any(detail['text'] == surface and detail['evidenceStatus'] == 'RESOLVED'
                     for detail in matches):
                attribution = 'MODEL_OCCURRENCE_OMISSION'
            elif all(detail['evidenceStatus'] == 'NOT_FOUND' for detail in matches):
                attribution = 'SURFACE_NOT_FOUND'
            else:
                attribution = 'SURFACE_VARIANT_NOT_BOUND'
        counts[attribution] += 1
        family = FAMILY[attribution]
        families[family] += 1
        rows.append({
            'occurrenceId': occ['occurrenceId'],
            'surface': surface,
            'semanticType': gold_type,
            'goldStatus': gold_status,
            'span': [gold_span[0], gold_span[1]],
            'attribution': attribution,
            'attributionFamily': family,
            'modelTypes': sorted({detail['type'] for detail in matches}),
            'binderStatuses': sorted({detail['evidenceStatus'] for detail in matches}),
        })

    positives = [row for row in rows if row['goldStatus'] != 'OUT_OF_SCOPE']
    covered = [row for row in positives if row['attribution'] != 'MODEL_OMISSION']
    correct_covered = [row for row in covered
                       if row['attribution'] in ('RESOLVED_CORRECT',
                                                 'BINDER_AMBIGUOUS_CORRECT_TYPE')]
    gold_by_span = {_span(occ): occ for occ in gold_occurrences}
    resolved_details = [d for d in binder_details
                        if d.get('evidenceStatus') == 'RESOLVED'
                        and d.get('canonicalStart') is not None]
    gold_matched_details = [d for d in resolved_details
                            if (d['canonicalStart'], d['canonicalEnd']) in gold_by_span]
    positive_spans = {_span(occ) for occ in gold_occurrences
                      if occ['annotationStatus'] != 'OUT_OF_SCOPE'}
    positive_matched_details = [d for d in gold_matched_details
                                if (d['canonicalStart'], d['canonicalEnd']) in positive_spans]
    out_of_scope_matched_details = [d for d in gold_matched_details
                                    if (d['canonicalStart'], d['canonicalEnd']) not in positive_spans]
    unmatched_resolved = len(resolved_details) - len(gold_matched_details)
    type_correct_details = sum(
        1 for d in gold_matched_details
        if d['type'] == gold_by_span[(d['canonicalStart'], d['canonicalEnd'])]['semanticType'])
    positive_type_correct = sum(
        1 for d in positive_matched_details
        if d['type'] == gold_by_span[(d['canonicalStart'], d['canonicalEnd'])]['semanticType'])
    positive_by_surface = {}
    for row in positives:
        positive_by_surface.setdefault(row['surface'], []).append(row)
    additional = [row for group in positive_by_surface.values() if len(group) > 1
                  for row in group[1:]]
    additional_correct = sum(1 for row in additional
                             if row['attribution'] == 'RESOLVED_CORRECT')
    summary = {
        'lexicalOccurrences': len(rows),
        'positiveOccurrences': len(positives),
        'outOfScopeOccurrences': len(rows) - len(positives),
        'surfaceCoverage': len(covered) / len(positives) if positives else 0.0,
        'resolvedCorrectRateOnSurfacesPresent': (len(correct_covered) / len(covered)
                                                 if covered else 0.0),
        'positiveOccurrenceRecall': (counts['RESOLVED_CORRECT'] / len(positives)
                                     if positives else 0.0),
        'returnedMentions': len(binder_details),
        'resolvedMentions': len(resolved_details),
        'goldMatchedResolvedMentions': len(gold_matched_details),
        'positiveGoldMatchedResolvedMentions': len(positive_matched_details),
        'outOfScopeGoldMatchedResolvedMentions': len(out_of_scope_matched_details),
        'unmatchedResolvedCandidates': unmatched_resolved,
        'typeAccuracyOnPositiveGoldMatchedMentions': (
            positive_type_correct / len(positive_matched_details)
            if positive_matched_details else 0.0),
        'typeAccuracyOnAllGoldMatchedMentions': (type_correct_details / len(gold_matched_details)
                                                 if gold_matched_details else 0.0),
        'additionalOccurrences': len(additional),
        'additionalOccurrenceRecall': (additional_correct / len(additional)
                                       if additional else 0.0),
        'attributionCounts': {key: counts[key] for key in ATTRIBUTIONS},
        'attributionFamilies': dict(sorted(families.items())),
        'rows': rows,
    }
    return summary


def main(argv=None):
    parser = argparse.ArgumentParser(description='Attribute semantic-run misses against Gold lexical occurrences')
    parser.add_argument('--run', type=Path, required=True)
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--out-json', type=Path, required=True)
    parser.add_argument('--out-md', type=Path, required=True)
    args = parser.parse_args(argv)
    run = json.loads((args.run / 'postflight.json').read_text())
    gold = json.loads(args.gold.read_text())
    occurrences = [o for o in gold['occurrences'] if o['producerTrack'] == 'LEXICAL']
    result = attribute(occurrences, run['binder']['details'])
    result['run'] = str(args.run)
    result['goldDatasetDigest'] = gold['datasetDigest']
    result['providerCalls'] = 0
    args.out_json.write_text(json.dumps(result, indent=2, sort_keys=True) + '\n')
    lines = [
        '# Semantic Run Offline Attribution',
        '',
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f"**Run:** `{args.run}`",
        '**Provider calls for this analysis:** 0',
        '',
        '## Summary',
        '',
        '| Metric | Value |',
        '|---|---:|',
        f"| Lexical occurrences | {result['lexicalOccurrences']} |",
        f"| Positive occurrences | {result['positiveOccurrences']} |",
        f"| Out-of-scope occurrences | {result['outOfScopeOccurrences']} |",
        f"| Positive surface coverage | {result['surfaceCoverage']:.3f} |",
        f"| Resolved-correct rate on surfaces present | {result['resolvedCorrectRateOnSurfacesPresent']:.3f} |",
        f"| Positive occurrence recall | {result['positiveOccurrenceRecall']:.3f} |",
        f"| Returned mentions | {result['returnedMentions']} |",
        f"| Resolved mentions | {result['resolvedMentions']} |",
        f"| Gold-matched resolved mentions | {result['goldMatchedResolvedMentions']} |",
        f"| Positive Gold-matched resolved mentions | {result['positiveGoldMatchedResolvedMentions']} |",
        f"| Out-of-scope Gold-matched resolved mentions | {result['outOfScopeGoldMatchedResolvedMentions']} |",
        f"| Unmatched resolved candidates (unscored) | {result['unmatchedResolvedCandidates']} |",
        f"| Type accuracy on positive Gold-matched mentions | {result['typeAccuracyOnPositiveGoldMatchedMentions']:.3f} |",
        f"| Type accuracy on all Gold-matched mentions | {result['typeAccuracyOnAllGoldMatchedMentions']:.3f} |",
        f"| Additional-occurrence recall | {result['additionalOccurrenceRecall']:.3f} |",
        '',
        'Positive surface coverage means the surface appears somewhere in model output; it is not occurrence recall. '
        'Resolved-correct rate on surfaces present excludes whole-surface omissions but still counts occurrence omissions. '
        'Type accuracy on positive Gold-matched mentions excludes out-of-scope Gold. Unmatched resolved candidates are '
        'unscored against the limited Gold inventory, not automatically false positives.',
        '',
        '## Attribution',
        '',
        '| Attribution | Count |',
        '|---|---:|',
    ]
    for key, count in result['attributionCounts'].items():
        lines.append(f'| {key} | {count} |')
    lines += [
        '',
        '## Attribution families',
        '',
        '| Family | Count |',
        '|---|---:|',
    ]
    for key, count in result['attributionFamilies'].items():
        lines.append(f'| {key} | {count} |')
    lines += [
        '',
        '## Occurrence detail',
        '',
        '| Surface | Gold type | Span | Gold status | Attribution | Family | Model types | Binder statuses |',
        '|---|---|---|---|---|---|---|---|',
    ]
    for row in result['rows']:
        lines.append(
            f"| `{row['surface']}` | {row['semanticType']} | {row['span'][0]}–{row['span'][1]} | "
            f"{row['goldStatus']} | {row['attribution']} | {row['attributionFamily']} | "
            f"{', '.join(row['modelTypes']) or '—'} | {', '.join(row['binderStatuses']) or '—'} |")
    lines += [
        '',
        '`BINDER_AMBIGUOUS_*` means the model supplied a matching surface/type but the '
        'binder correctly refused to guess among repeated occurrences. It is not '
        'automatically a semantic omission. `MODEL_OCCURRENCE_OMISSION` means the model '
        'returned one exact-surface mention that resolved elsewhere but did not return '
        'this occurrence. `SURFACE_VARIANT_NOT_BOUND` means the model returned a case '
        'variant (for example `Node` vs `node`) that did not match the exact Gold source '
        'surface, so the exact-text binder found different spans.',
        '',
        'This analysis reads the frozen run package and Gold dataset only. It does not '
        'modify the run package and makes no provider calls.',
    ]
    args.out_md.write_text('\n'.join(lines) + '\n')
    print(json.dumps({k: result[k] for k in (
        'lexicalOccurrences', 'positiveOccurrences', 'outOfScopeOccurrences',
        'surfaceCoverage', 'resolvedCorrectRateOnSurfacesPresent', 'positiveOccurrenceRecall',
        'positiveGoldMatchedResolvedMentions', 'typeAccuracyOnPositiveGoldMatchedMentions',
        'unmatchedResolvedCandidates', 'additionalOccurrenceRecall', 'attributionCounts')}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
