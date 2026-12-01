#!/usr/bin/env python3
"""Deterministic offline A/B/C comparison for the Option C architecture."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_ROOT = REPO_ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-abc'
REQUIRED_CASES = {'crossReleaseMapping', 'sameReleaseConflict', 'derivedPremiseSuperseded',
                  'compatibleAlternatives', 'identicalReruns'}


def canonical_json(value) -> str:
    return json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False)


def sha256_text(value: str) -> str:
    return 'sha256:' + hashlib.sha256(value.encode('utf-8')).hexdigest()


def sha256_file(path: Path) -> str:
    return 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()


def rate(numerator: int, denominator: int) -> float:
    return round(numerator / denominator, 6) if denominator else 0.0


def load_fixture(root: Path = DEFAULT_ROOT) -> dict:
    manifest = json.loads((root / 'manifest.json').read_text())
    for relative, expected in manifest['inputChecksums'].items():
        actual = sha256_file(REPO_ROOT / relative)
        if actual != expected:
            raise ValueError(f'input checksum mismatch for {relative}: {actual} != {expected}')
    return json.loads((root / manifest['fixture']).read_text())


def validate_fixture(fixture: dict) -> None:
    if set(fixture['arms']) != {'A', 'B', 'C'}:
        raise ValueError('fixture must define exactly arms A, B, and C')
    missing = REQUIRED_CASES - set(fixture.get('cases', {}))
    if missing:
        raise ValueError(f'missing discriminating cases: {sorted(missing)}')
    occurrences = {o['occurrenceId'] for doc in fixture['documents'] for o in doc['occurrences']}
    for assertion in fixture['gold']['assertions'] + fixture['gold']['validUnannotated']:
        if not set(assertion['occurrenceIds']) <= occurrences:
            raise ValueError(f"Gold assertion references unknown occurrence: {assertion['assertionKey']}")
    for arm_name, arm in fixture['arms'].items():
        for output in arm['semanticOutputs']:
            if output['occurrenceId'] not in occurrences:
                raise ValueError(f'{arm_name} references unknown occurrence: {output["occurrenceId"]}')
    c = fixture['arms']['C']
    if not any(o.get('alignment', {}).get('ontologyRelease') == 'v2' for o in c['semanticOutputs']):
        raise ValueError('C must exercise the second ontology release')
    if not any(d.get('expectedStatus') == 'STALE' and d.get('status') == 'STALE'
               for d in c.get('derivedFacts', [])):
        raise ValueError('C must invalidate a derived fact with a superseded premise')
    if not any(e.get('histories', 0) >= e.get('runs', 0) > 0 for e in c.get('executions', [])):
        raise ValueError('C must retain identical rerun histories')
    if not any(o.get('alignment', {}).get('compatibleAlternatives', 0) >=
               fixture['cases']['compatibleAlternatives']['count'] for o in c['semanticOutputs']):
        raise ValueError('C must preserve compatible alternatives')
    conflict_case = fixture['cases']['sameReleaseConflict']
    if not any(c_['occurrenceId'] == conflict_case['occurrenceId'] and c_.get('preserved')
               for c_ in c.get('conflicts', [])):
        raise ValueError('C must preserve the same-release conflict')


def _alignment_matches(actual: dict, expected: dict) -> bool:
    candidates = [expected] + expected.get('alternateAlignments', [])
    return any(all(actual.get(key) == candidate.get(key) for key in
                   ('ontologyRelease', 'property', 'subjectClass', 'objectClass'))
               for candidate in candidates)


def evaluate_arm(fixture: dict, arm: dict) -> dict:
    gold = fixture['gold']
    gold_by_key = {a['assertionKey']: a for a in gold['assertions']}
    valid_by_key = {a['assertionKey']: a for a in gold['validUnannotated']}
    outputs = arm['semanticOutputs']
    matched = {o['goldKey'] for o in outputs if o.get('goldKey') in gold_by_key}
    true_positive_keys = matched
    false_positive_keys = {o['assertionKey'] for o in outputs
                           if not o.get('goldKey') and not o.get('validKey')}
    false_negative_keys = set(gold_by_key) - matched
    retained_valid = {o['validKey'] for o in outputs if o.get('validKey') in valid_by_key}
    accepted = [o for o in outputs if o.get('goldKey') in gold_by_key
                and o.get('alignment', {}).get('accepted')]
    correct_alignments = [o for o in accepted if
                          _alignment_matches(o['alignment'], gold_by_key[o['goldKey']]['expectedAlignment'])]
    entity_outputs = [o for o in outputs if o.get('entityResolution') not in (None, 'NOT_APPLICABLE')]
    entity_correct = [o for o in entity_outputs if o['entityResolution'] == 'CORRECT']
    conflicts = arm.get('conflicts', [])
    derived = arm.get('derivedFacts', [])
    stale_expected = [d for d in derived if d.get('expectedStatus') == 'STALE']
    stale_correct = [d for d in stale_expected if d.get('status') == 'STALE']
    executions = arm.get('executions', [])
    return {
        'semantic': {
            'truePositives': len(true_positive_keys),
            'falsePositives': len(false_positive_keys),
            'falseNegatives': len(false_negative_keys),
            'precision': rate(len(true_positive_keys), len(true_positive_keys) + len(false_positive_keys)),
            'recall': rate(len(true_positive_keys), len(true_positive_keys) + len(false_negative_keys)),
        },
        'validUnannotated': {
            'available': len(valid_by_key),
            'retained': len(retained_valid),
            'retentionRate': rate(len(retained_valid), len(valid_by_key)),
        },
        'evidenceBinding': {
            'valid': sum(1 for o in outputs if o.get('evidenceValid')),
            'total': len(outputs),
            'validity': rate(sum(1 for o in outputs if o.get('evidenceValid')), len(outputs)),
        },
        'relationCompleteness': {
            'complete': sum(1 for o in outputs if o.get('relationComplete')),
            'total': len(outputs),
            'rate': rate(sum(1 for o in outputs if o.get('relationComplete')), len(outputs)),
        },
        'alignment': {
            'correct': len(correct_alignments),
            'accepted': len(accepted),
            'precision': rate(len(correct_alignments), len(accepted)),
            'conflictsTotal': len(conflicts),
            'conflictsPreserved': sum(1 for c in conflicts if c.get('preserved')),
            'conflictPreservation': rate(sum(1 for c in conflicts if c.get('preserved')), len(conflicts)),
        },
        'entityResolution': {
            'correct': len(entity_correct),
            'total': len(entity_outputs),
            'quality': rate(len(entity_correct), len(entity_outputs)),
        },
        'realignment': {
            'reExtractions': sum(o.get('realignment', {}).get('reExtractions', 0) for o in outputs),
            'informationLoss': sum(o.get('realignment', {}).get('informationLoss', 0) for o in outputs),
            'reExtractionFree': all(o.get('realignment', {}).get('reExtractions', 0) == 0 for o in outputs),
        },
        'provenance': {
            'complete': sum(1 for o in outputs if o.get('provenanceComplete')),
            'total': len(outputs),
            'completeness': rate(sum(1 for o in outputs if o.get('provenanceComplete')), len(outputs)),
        },
        'governance': {
            'derivedFacts': len(derived),
            'staleExpected': len(stale_expected),
            'staleCorrect': len(stale_correct),
            'staleCorrectness': rate(len(stale_correct), len(stale_expected)),
        },
        'executionHistory': {
            'required': len(executions),
            'retained': sum(1 for e in executions if e.get('histories', 0) >= e.get('runs', 0)),
            'retentionRate': rate(sum(1 for e in executions if e.get('histories', 0) >= e.get('runs', 0)), len(executions)),
        },
    }


def evaluate(fixture: dict) -> dict:
    validate_fixture(fixture)
    arms = {name: evaluate_arm(fixture, arm) for name, arm in sorted(fixture['arms'].items())}
    payload = {
        'experimentId': fixture['experimentId'],
        'fixtureVersion': fixture['fixtureVersion'],
        'evidenceClass': fixture['evidenceClass'],
        'goldId': fixture['gold']['goldId'],
        'goldScope': fixture['gold']['scope'],
        'ontologyReleases': sorted(fixture['ontologyReleases']),
        'arms': arms,
    }
    payload['determinism'] = {'checksum': sha256_text(canonical_json(payload))}
    return payload


def render_markdown(results: dict) -> str:
    lines = [
        f"# {results['experimentId']}",
        '',
        f"- Evidence class: `{results['evidenceClass']}`",
        f"- Gold: `{results['goldId']}` ({results['goldScope']})",
        f"- Ontology releases: {', '.join(results['ontologyReleases'])}",
        f"- Results checksum: `{results['determinism']['checksum']}`",
        '',
        '| Metric | A | B | C |',
        '|---|---:|---:|---:|',
    ]
    rows = [
        ('Semantic precision', 'semantic', 'precision'),
        ('Semantic recall', 'semantic', 'recall'),
        ('Valid-unannotated retention', 'validUnannotated', 'retentionRate'),
        ('Evidence validity', 'evidenceBinding', 'validity'),
        ('Relation completeness', 'relationCompleteness', 'rate'),
        ('Alignment precision', 'alignment', 'precision'),
        ('Conflict preservation', 'alignment', 'conflictPreservation'),
        ('Entity-resolution quality', 'entityResolution', 'quality'),
        ('Provenance completeness', 'provenance', 'completeness'),
        ('Stale-derived correctness', 'governance', 'staleCorrectness'),
        ('Execution-history retention', 'executionHistory', 'retentionRate'),
    ]
    for label, section, key in rows:
        lines.append(f"| {label} | " + ' | '.join(
            f"{results['arms'][arm][section][key]:.6f}" for arm in ('A', 'B', 'C')) + ' |')
    lines.append('')
    for arm in ('A', 'B', 'C'):
        realignment = results['arms'][arm]['realignment']
        lines.append(f"- **{arm}** re-extractions: {realignment['reExtractions']}; "
                     f"information loss: {realignment['informationLoss']}; "
                     f"re-extraction-free: {str(realignment['reExtractionFree']).lower()}")
    lines.append('')
    return '\n'.join(lines)


def write_results(root: Path, out: Path) -> dict:
    results = evaluate(load_fixture(root))
    out.mkdir(parents=True, exist_ok=True)
    json_text = json.dumps(results, indent=2, sort_keys=True) + '\n'
    markdown = render_markdown(results)
    (out / 'results.json').write_text(json_text)
    (out / 'results.md').write_text(markdown)
    checksums = {
        'results.json': sha256_text(json_text),
        'results.md': sha256_text(markdown),
    }
    (out / 'SHA256SUMS').write_text(''.join(
        f'{digest}  {name}\n' for name, digest in sorted(checksums.items())))
    return results


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=DEFAULT_ROOT)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    results = write_results(args.root, args.out)
    print(render_markdown(results))


if __name__ == '__main__':
    main()
