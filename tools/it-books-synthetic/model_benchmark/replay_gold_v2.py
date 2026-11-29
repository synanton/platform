#!/usr/bin/env python3
"""Deterministic offline replay against an adjudicated Gold v2 revision.

Supports explicit lexical-only and all-track evaluation scopes. The producer is
a deterministic seed inventory, not a model; no inference or external calls occur.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parents[1]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(TOOLS / 'knowledge-annotation'))
sys.path.insert(0, str(TOOLS / 'it-books-synthetic'))

from capture import write_run  # noqa: E402
from gold_v2 import (  # noqa: E402
    load_gold_v2, lexical_gold, lexical_inventory, track_gold, track_inventory,
)
from track_eval import OccurrenceTrackEvaluator  # noqa: E402
from v6a_eval import Candidate, EvaluationMode, LexicalEvaluator, Span  # noqa: E402
from validate_gold_v2 import validate_dataset  # noqa: E402

ALL_TRACKS = ('STRUCTURAL', 'METADATA', 'LEXICAL')
SCOPES = {
    'LEXICAL_ONLY': ('LEXICAL',),
    'ALL_TRACKS': ALL_TRACKS,
}
PRODUCER = {
    'kind': 'DETERMINISTIC_RULE',
    'id': 'gold-v2-seed-inventory-replay',
    'implementation': 'inventory_candidates() from a validated Gold v2 candidate dataset',
    'model': None,
    'sampling': None,
}
PROMPT = {
    'kind': 'NONE',
    'reason': 'deterministic seed inventory uses no prompt',
}


def _digest(value) -> str:
    payload = value if isinstance(value, str) else json.dumps(
        value, sort_keys=True, separators=(',', ':'))
    return 'sha256:' + hashlib.sha256(payload.encode('utf-8')).hexdigest()


def _checksums_ok(run_dir: Path) -> bool:
    for line in (run_dir / 'SHA256SUMS').read_text().splitlines():
        expected, name = line.split('  ', 1)
        if expected != hashlib.sha256((run_dir / name).read_bytes()).hexdigest():
            return False
    return True


def inventory_candidates(inventory: dict, tracks) -> list[Candidate]:
    validate_dataset(inventory)
    tracks = set(tracks)
    source_version = inventory['source']['sourceVersion']
    candidates = []
    for occurrence in inventory['occurrences']:
        track = occurrence['producerTrack']
        if track not in tracks:
            continue
        span = occurrence['span']
        candidates.append(Candidate(
            candidate_id=occurrence['occurrenceId'],
            surface=occurrence['surface'],
            proposed_type=occurrence['semanticType'],
            producer_track=track.lower(),
            document_span=Span(span['start'], span['end']),
            evidence={
                'sourceVersionId': source_version,
                'extractionGeneration': 'seed-inventory-v1',
                'projectionDigest': occurrence['canonicalIdentity']['digest'],
            },
        ))
    return candidates


def _evaluate_tracks(gold: dict, candidates: list[Candidate], canonical: str,
                     tracks) -> dict:
    source_version = gold['source']['sourceVersion']
    results = {}
    for track in tracks:
        track_candidates = [c for c in candidates if c.producer_track == track.lower()]
        if track == 'LEXICAL':
            result = LexicalEvaluator().evaluate(
                lexical_gold(gold), track_candidates, canonical, source_version,
                lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE)
        else:
            result = OccurrenceTrackEvaluator().evaluate(
                track, track_gold(gold, track), track_candidates, canonical,
                source_version, track_inventory(gold, track))
        results[track] = result
    return results


def run_replay(gold_path: Path, inventory_path: Path, canonical_path: Path,
               out_dir: Path, scope: str = 'LEXICAL_ONLY',
               expected_digest: str | None = None) -> dict:
    if scope not in SCOPES:
        raise ValueError(f'unsupported scope: {scope}')
    tracks = SCOPES[scope]
    gold = load_gold_v2(gold_path)
    validation = validate_dataset(gold)
    if expected_digest and gold['datasetDigest'] != expected_digest:
        raise ValueError(
            f'gold digest mismatch: {gold["datasetDigest"]} != {expected_digest}')
    inventory = json.loads(Path(inventory_path).read_text())
    inventory_validation = validate_dataset(inventory)
    canonical = Path(canonical_path).read_text()
    canonical_digest = _digest(canonical)
    if canonical_digest != gold['source']['canonicalProjection']['digest']:
        raise ValueError(
            f'canonical digest mismatch: {canonical_digest} != '
            f'{gold["source"]["canonicalProjection"]["digest"]}')

    candidates = inventory_candidates(inventory, tracks)
    track_results = _evaluate_tracks(gold, candidates, canonical, tracks)
    evaluated = {
        'scope': scope,
        'tracks': {track: result.to_dict() for track, result in track_results.items()},
        'outcome': 'PASS' if all(
            result.outcome.value == 'PASS' for result in track_results.values()) else 'FAIL',
    }
    raw = [
        {
            'candidateId': candidate.candidate_id,
            'track': candidate.producer_track.upper(),
            'surface': candidate.surface,
            'proposedType': candidate.proposed_type,
            'span': [candidate.document_span.start, candidate.document_span.end],
            'evidence': candidate.evidence,
        }
        for candidate in candidates
    ]

    prompt_digest = _digest(PROMPT)
    configuration = {
        'scope': scope,
        'tracks': list(tracks),
        'mode': 'SELECTED_OCCURRENCE',
        'producer': PRODUCER,
        'prompt': PROMPT,
        'evaluatorVersion': 'layered-occurrence-v1',
    }
    manifest = {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': f'gold-v2-rev{gold["datasetRevision"]}-seed-replay-{scope.lower().replace("_", "-")}',
        'profile': 'SYNTHETIC',
        'provider': 'deterministic-seed-inventory',
        'modelId': 'NONE',
        'modelRevision': 'NONE',
        'runtime': 'python',
        'quantization': 'none',
        'corpusDigest': canonical_digest,
        'promptDigest': prompt_digest,
        'schemaDigest': _digest('knowledge-annotation-v1'),
        'evaluatorVersion': 'layered-occurrence-v1',
        'configurationDigest': _digest(configuration),
        'harnessVersion': 'gold-v2-replay-v2',
        'createdAt': '2026-11-29T00:00:00Z',
        'evaluationScope': scope,
        'tracksEvaluated': list(tracks),
        'tracksDeferred': [track for track in ALL_TRACKS if track not in tracks],
        'evaluationMode': 'SELECTED_OCCURRENCE',
        'producer': PRODUCER,
        'promptProvenance': {**PROMPT, 'digest': prompt_digest},
        'goldDatasetId': validation['datasetId'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'goldDatasetDigest': gold['datasetDigest'],
        'goldAdjudicationPolicy': gold.get('annotationPolicy', {}).get('guidelinesVersion'),
        'candidateDatasetId': inventory_validation['datasetId'],
        'candidateDatasetDigest': inventory['datasetDigest'],
        'sourceCanonicalDigest': canonical_digest,
    }

    out_dir = Path(out_dir)
    run_a, run_b = out_dir / 'run-a', out_dir / 'run-b'
    write_run(run_a, manifest, raw, evaluated)
    write_run(run_b, manifest, raw, evaluated)
    identical = {
        'rawCandidates': (run_a / 'raw-candidates.json').read_bytes() ==
        (run_b / 'raw-candidates.json').read_bytes(),
        'evaluatedResults': (run_a / 'evaluated-results.json').read_bytes() ==
        (run_b / 'evaluated-results.json').read_bytes(),
        'manifest': (run_a / 'manifest.json').read_bytes() ==
        (run_b / 'manifest.json').read_bytes(),
    }
    checksums = _checksums_ok(run_a) and _checksums_ok(run_b)
    track_summaries = {}
    for track, result in track_results.items():
        categories = Counter(f['category'] for f in result.to_dict()['findings'])
        track_summaries[track] = {
            'outcome': result.outcome.value,
            'metrics': result.to_dict()['metrics'],
            'categoryCounts': dict(sorted(categories.items())),
        }
    check = {
        'status': 'PASS' if all(identical.values()) and checksums else 'FAIL',
        'evaluationScope': scope,
        'tracksEvaluated': list(tracks),
        'tracksDeferred': [track for track in ALL_TRACKS if track not in tracks],
        'goldDatasetId': validation['datasetId'],
        'goldDatasetDigest': gold['datasetDigest'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'candidateDatasetId': inventory_validation['datasetId'],
        'candidateDatasetDigest': inventory['datasetDigest'],
        'evaluatedOutcome': evaluated['outcome'],
        'trackSummaries': track_summaries,
        'identical': identical,
        'checksumsVerified': checksums,
    }
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / 'replay-check.json').write_text(
        json.dumps(check, indent=2, sort_keys=True) + '\n')
    if check['status'] != 'PASS':
        raise RuntimeError(f'replay verification failed: {check}')
    return check


def main(argv=None):
    parser = argparse.ArgumentParser(
        description='Replay a candidate inventory against an adjudicated Gold v2 revision')
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--inventory', type=Path, required=True)
    parser.add_argument('--canonical', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--scope', choices=sorted(SCOPES), default='LEXICAL_ONLY')
    parser.add_argument('--expected-digest')
    args = parser.parse_args(argv)
    print(json.dumps(run_replay(args.gold, args.inventory, args.canonical, args.out,
                                scope=args.scope, expected_digest=args.expected_digest),
                     indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
