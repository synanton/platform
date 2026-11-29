#!/usr/bin/env python3
"""End-to-end offline reproducibility demo using an adjudicated Gold v2 fixture."""
from __future__ import annotations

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

FIXTURE = HERE / 'fixtures' / 'offline-demo'


def _digest(value) -> str:
    payload = value if isinstance(value, str) else json.dumps(value, sort_keys=True, separators=(',', ':'))
    return 'sha256:' + hashlib.sha256(payload.encode('utf-8')).hexdigest()


def _load_candidates(path: Path) -> list[Candidate]:
    raw = json.loads(path.read_text())
    return [Candidate(candidate_id=item['candidateId'], surface=item['surface'],
                      proposed_type=item['proposedType'],
                      document_span=Span(*item['span']), evidence=item['evidence'])
            for item in raw]


def _verify_checksums(run_dir: Path) -> bool:
    for line in (run_dir / 'SHA256SUMS').read_text().splitlines():
        expected, name = line.split('  ', 1)
        actual = hashlib.sha256((run_dir / name).read_bytes()).hexdigest()
        if expected != actual:
            return False
    return True


def run_offline_demo(out_dir: Path) -> dict:
    out_dir = Path(out_dir)
    gold_path = FIXTURE / 'gold-v2-adjudicated.json'
    canonical_path = FIXTURE / 'canonical-text.txt'
    candidates_path = FIXTURE / 'raw-candidates.json'

    gold = load_gold_v2(gold_path)
    validation = validate_dataset(gold)
    canonical = canonical_path.read_text()
    candidates = _load_candidates(candidates_path)
    result = LexicalEvaluator().evaluate(
        lexical_gold(gold), candidates, canonical, gold['source']['sourceVersion'],
        lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE)
    evaluated = result.to_dict()
    raw = json.loads(candidates_path.read_text())

    manifest = {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'offline-demo-replay',
        'profile': 'SYNTHETIC',
        'provider': 'fixture',
        'modelId': 'offline-demo-fixture',
        'modelRevision': 'v1',
        'runtime': 'python',
        'quantization': 'none',
        'corpusDigest': _digest(canonical),
        'promptDigest': _digest('offline-demo-no-prompt'),
        'schemaDigest': _digest('knowledge-annotation-v1'),
        'evaluatorVersion': 'v6a-layered-v1',
        'configurationDigest': _digest({'mode': 'SELECTED_OCCURRENCE', 'harness': 'offline-demo-v1'}),
        'harnessVersion': 'model-benchmark-offline-demo-v1',
        'createdAt': '2026-11-29T00:00:00Z',
        'goldDatasetId': validation['datasetId'],
        'goldDatasetDigest': gold['datasetDigest'],
    }
    run_a, run_b = out_dir / 'run-a', out_dir / 'run-b'
    write_run(run_a, manifest, raw, evaluated)
    write_run(run_b, manifest, raw, evaluated)

    identical = {
        'rawCandidates': (run_a / 'raw-candidates.json').read_bytes() == (run_b / 'raw-candidates.json').read_bytes(),
        'evaluatedResults': (run_a / 'evaluated-results.json').read_bytes() == (run_b / 'evaluated-results.json').read_bytes(),
        'manifest': (run_a / 'manifest.json').read_bytes() == (run_b / 'manifest.json').read_bytes(),
    }
    checksums = _verify_checksums(run_a) and _verify_checksums(run_b)
    category_counts = Counter(f['category'] for f in evaluated['findings'])
    check = {
        'status': 'PASS' if all(identical.values()) and checksums else 'FAIL',
        'goldDatasetId': validation['datasetId'],
        'goldDatasetDigest': gold['datasetDigest'],
        'goldDatasetStatus': validation['datasetStatus'],
        'goldOccurrences': validation['occurrenceCount'],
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
    import argparse
    parser = argparse.ArgumentParser(description='Run the end-to-end offline reproducibility demo')
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args(argv)
    print(json.dumps(run_offline_demo(args.out), indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
