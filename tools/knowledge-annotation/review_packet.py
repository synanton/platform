#!/usr/bin/env python3
"""Build human-readable review packets and coverage reports for Gold v2 candidates."""
from __future__ import annotations

import argparse
import collections
import csv
import json
from pathlib import Path

from review import build_queue
from validate_gold_v2 import validate_dataset


def context_window(canonical: str, start: int, end: int, radius: int = 40) -> str:
    left = max(0, start - radius)
    right = min(len(canonical), end + radius)
    return canonical[left:start] + '[' + canonical[start:end] + ']' + canonical[end:right]


def build_packet(dataset: dict, canonical: str, radius: int = 40,
                 proposal: dict | None = None) -> list[dict]:
    validate_dataset(dataset)
    proposal_index = {}
    if proposal:
        proposal_index = {decision.get('occurrenceId'): decision
                          for decision in proposal.get('decisions', [])
                          if decision.get('occurrenceId')}
    rows = []
    for item in build_queue(dataset)['queue']:
        span = item['span']
        row = {
            'occurrenceId': item['occurrenceId'],
            'producerTrack': item['producerTrack'],
            'semanticType': item['semanticType'],
            'surface': item['surface'],
            'start': span['start'],
            'end': span['end'],
            'context': context_window(canonical, span['start'], span['end'], radius).rstrip(),
            'seedStatus': item['annotationStatus'],
            'notes': item['notes'],
        }
        proposed = proposal_index.get(item['occurrenceId'], {})
        if proposal:
            row.update({
                'proposedStatus': proposed.get('annotationStatus', ''),
                'confidence': proposed.get('confidence', ''),
                'rationale': proposed.get('rationale', '').rstrip(),
                'sourceContext': proposed.get('sourceContext', '').rstrip(),
            })
        rows.append(row)
    return rows


def _merged(intervals):
    merged = []
    for start, end in sorted(intervals):
        if not merged or start > merged[-1][1]:
            merged.append([start, end])
        else:
            merged[-1][1] = max(merged[-1][1], end)
    return merged


def uncovered_ranges(intervals, length):
    gaps = []
    cursor = 0
    for start, end in _merged(intervals):
        if start > cursor:
            gaps.append([cursor, start])
        cursor = max(cursor, end)
    if cursor < length:
        gaps.append([cursor, length])
    return gaps


def coverage_report(dataset: dict, canonical: str) -> dict:
    validate_dataset(dataset)
    by_track = collections.defaultdict(list)
    statuses = collections.Counter()
    review = collections.Counter()
    surfaces = collections.Counter()
    types = collections.Counter()
    for occurrence in dataset['occurrences']:
        span = occurrence['span']
        by_track[occurrence['producerTrack']].append((span['start'], span['end']))
        statuses[occurrence['annotationStatus']] += 1
        review[occurrence['reviewStatus']] += 1
        surfaces[occurrence['surface']] += 1
        types[occurrence['semanticType']] += 1
    tracks = {}
    for track, intervals in sorted(by_track.items()):
        merged = _merged(intervals)
        covered = sum(end - start for start, end in merged)
        tracks[track] = {
            'occurrences': len(intervals),
            'coveredChars': covered,
            'coverageRatio': covered / len(canonical) if canonical else 0.0,
            'gapRanges': uncovered_ranges(intervals, len(canonical)),
        }
    return {
        'datasetId': dataset['datasetId'],
        'datasetRevision': dataset['datasetRevision'],
        'datasetStatus': dataset['datasetStatus'],
        'sourceLength': len(canonical),
        'trackCounts': dict(sorted(collections.Counter(
            o['producerTrack'] for o in dataset['occurrences']).items())),
        'statusCounts': dict(sorted(statuses.items())),
        'reviewCounts': dict(sorted(review.items())),
        'semanticTypeCounts': dict(sorted(types.items())),
        'surfaceCounts': dict(sorted(surfaces.items())),
        'repeatedSurfaces': {s: n for s, n in sorted(surfaces.items()) if n > 1},
        'tracks': tracks,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description='Build review packets and coverage reports')
    sub = parser.add_subparsers(dest='command', required=True)
    packet = sub.add_parser('packet')
    packet.add_argument('dataset', type=Path)
    packet.add_argument('--canonical', type=Path, required=True)
    packet.add_argument('--proposal', type=Path)
    packet.add_argument('--out', type=Path, required=True)
    coverage = sub.add_parser('coverage')
    coverage.add_argument('dataset', type=Path)
    coverage.add_argument('--canonical', type=Path, required=True)
    coverage.add_argument('--out', type=Path, required=True)
    args = parser.parse_args(argv)
    dataset = json.loads(args.dataset.read_text())
    canonical = args.canonical.read_text()
    if args.command == 'packet':
        proposal = json.loads(args.proposal.read_text()) if args.proposal else None
        rows = build_packet(dataset, canonical, proposal=proposal)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        with args.out.open('w', newline='') as handle:
            writer = csv.DictWriter(handle, fieldnames=list(rows[0]) if rows else [])
            writer.writeheader()
            writer.writerows(rows)
        print(json.dumps({'status': 'PASS', 'rows': len(rows), 'out': str(args.out)}, indent=2))
    else:
        report = coverage_report(dataset, canonical)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(json.dumps(report, indent=2, sort_keys=True) + '\n')
        print(json.dumps({'status': 'PASS', 'tracks': report['trackCounts'], 'out': str(args.out)}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
