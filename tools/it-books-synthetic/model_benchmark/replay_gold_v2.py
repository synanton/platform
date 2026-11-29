#!/usr/bin/env python3
"""Deterministic offline replay of a seed-candidate inventory against an adjudicated Gold v2 revision."""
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
from gold_v2 import lexical_gold, lexical_inventory, load_gold_v2  # noqa: E402
from v6a_eval import Candidate, EvaluationMode, LexicalEvaluator, Span  # noqa: E402
from validate_gold_v2 import validate_dataset  # noqa: E402


def _digest(value) -> str:
    payload = value if isinstance(value, str) else json.dumps(value, sort_keys=True, separators=(',', ':'))
    return 'sha256:' + hashlib.sha256(payload.encode('utf-8')).hexdigest()


def _checksums_ok(run_dir: Path) -> bool:
    for line in (run_dir / 'SHA256SUMS').read_text().splitlines():
        expected, name = line.split('  ', 1)
        if expected != hashlib.sha256((run_dir / name).read_bytes()).hexdigest():
            return False
    return True


def inventory_candidates(inventory: dict) -> list[Candidate]:
    validate_dataset(inventory)
    source_version = inventory['source']['sourceVersion']
    candidates = []
    for occurrence in inventory['occurrences']:
        if occurrence['producerTrack'] != 'LEXICAL':
            continue
        span = occurrence['span']
        candidates.append(Candidate(
            candidate_id=occurrence['occurrenceId'],
            surface=occurrence['surface'],
            proposed_type=occurrence['semanticType'],
            document_span=Span(span['start'], span['end']),
            evidence={
                'sourceVersionId': source_version,
                'extractionGeneration': 'seed-inventory-v1',
                'projectionDigest': occurrence['canonicalIdentity']['digest'],
            },
        ))
    return candidates


def run_replay(gold_path: Path, inventory_path: Path, canonical_path: Path, out_dir: Path) -> dict:
    gold = load_gold_v2(gold_path)
    validation = validate_dataset(gold)
    inventory = json.loads(Path(inventory_path).read_text())
    inventory_validation = validate_dataset(inventory)
    canonical = Path(canonical_path).read_text()
    canonical_digest = _digest(canonical)
    expected_digest = gold['source']['canonicalProjection']['digest']
    if canonical_digest != expected_digest:
        raise ValueError(f'canonical digest mismatch: {canonical_digest} != {expected_digest}')

    candidates = inventory_candidates(inventory)
    result = LexicalEvaluator().evaluate(
        lexical_gold(gold), candidates, canonical, gold['source']['sourceVersion'],
        lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE)
    evaluated = result.to_dict()
    raw = [
        {
            'candidateId': candidate.candidate_id,
            'surface': candidate.surface,
            'proposedType': candidate.proposed_type,
            'span': [candidate.document_span.start, candidate.document_span.end],
            'evidence': candidate.evidence,
        }
        for candidate in candidates
    ]

    manifest = {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'gold-v2-rev2-seed-replay',
        'profile': 'SYNTHETIC',
        'provider': 'seed-inventory',
        'modelId': 'seed-inventory',
        'modelRevision': 'v1',
        'runtime': 'python',
        'quantization': 'none',
        'corpusDigest': canonical_digest,
        'promptDigest': _digest('seed-inventory-no-prompt'),
        'schemaDigest': _digest('knowledge-annotation-v1'),
        'evaluatorVersion': 'v6a-layered-v1',
        'configurationDigest': _digest({'mode': 'SELECTED_OCCURRENCE', 'producer': 'seed-inventory-v1'}),
        'harnessVersion': 'gold-v2-replay-v1',
        'createdAt': '2026-11-29T00:00:00Z',
        'goldDatasetId': validation['datasetId'],
        'goldDatasetDigest': gold['datasetDigest'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'candidateDatasetId': inventory_validation['datasetId'],
        'candidateDatasetDigest': inventory['datasetDigest'],
    }

    out_dir = Path(out_dir)
    run_a, run_b = out_dir / 'run-a', out_dir / 'run-b'
    write_run(run_a, manifest, raw, evaluated)
    write_run(run_b, manifest, raw, evaluated)
    identical = {
        'rawCandidates': (run_a / 'raw-candidates.json').read_bytes() == (run_b / 'raw-candidates.json').read_bytes(),
        'evaluatedResults': (run_a / 'evaluated-results.json').read_bytes() == (run_b / 'evaluated-results.json').read_bytes(),
        'manifest': (run_a / 'manifest.json').read_bytes() == (run_b / 'manifest.json').read_bytes(),
    }
    checksums = _checksums_ok(run_a) and _checksums_ok(run_b)
    category_counts = Counter(f['category'] for f in evaluated['findings'])
    check = {
        'status': 'PASS' if all(identical.values()) and checksums else 'FAIL',
        'goldDatasetId': validation['datasetId'],
        'goldDatasetDigest': gold['datasetDigest'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'candidateDatasetId': inventory_validation['datasetId'],
        'candidateDatasetDigest': inventory['datasetDigest'],
        'expectedLexicalOccurrences': len(lexical_gold(gold)['mentions']),
        'evaluatedOutcome': evaluated['outcome'],
        'categoryCounts': dict(sorted(category_counts.items())),
        'identical': identical,
        'checksumsVerified': checksums,
    }
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / 'replay-check.json').write_text(json.dumps(check, indent=2, sort_keys=True) + '\n')
    if check['status'] != 'PASS':
        raise RuntimeError(f'replay verification failed: {check}')
    return check


def main(argv=None):
    parser = argparse.ArgumentParser(description='Replay a candidate inventory against an adjudicated Gold v2 revision')
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--inventory', type=Path, required=True)
    parser.add_argument('--canonical', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args(argv)
    print(json.dumps(run_replay(args.gold, args.inventory, args.canonical, args.out),
                     indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
