#!/usr/bin/env python3
"""Deterministic B-versus-C STP experiment for the Option C architecture (#1069)."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_ROOT = REPO_ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stp'
DIMENSIONS = {
    'relation': 'relationCompleteness',
    'arguments': 'argumentRoles',
    'semanticType': 'semanticTypeConsistency',
    'modality': 'modality',
    'attribution': 'attribution',
    'temporal': 'temporal',
    'qualifiers': 'qualifiers',
}


def canonical_json(value) -> str:
    return json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False)


def sha256_text(value: str) -> str:
    return 'sha256:' + hashlib.sha256(value.encode('utf-8')).hexdigest()


def sha256_file(path: Path) -> str:
    return 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()


def rate(numerator: int, denominator: int) -> float | None:
    return round(numerator / denominator, 6) if denominator else None


def resolve(root: Path, relative: str) -> Path:
    path = root / relative
    return path if path.exists() else REPO_ROOT / relative


def load_fixture(root: Path = DEFAULT_ROOT) -> dict:
    manifest = json.loads((root / 'manifest.json').read_text())
    for relative, expected in manifest['inputChecksums'].items():
        actual = sha256_file(resolve(root, relative))
        if actual != expected:
            raise ValueError(f'input checksum mismatch for {relative}: {actual} != {expected}')
    return json.loads((root / manifest['fixture']).read_text())


def validate_fixture(fixture: dict) -> None:
    if set(fixture['arms']) != {'B', 'C'}:
        raise ValueError('fixture must define exactly arms B and C')
    inventory = {c['candidateId'] for c in fixture['candidateInventory']}
    if not inventory:
        raise ValueError('candidate inventory is empty')
    for arm_name, arm in fixture['arms'].items():
        candidate_ids = {o['candidateId'] for o in arm['outputs']}
        if candidate_ids != inventory:
            raise ValueError(f'{arm_name} candidate parity failed: '
                             f'missing={sorted(inventory - candidate_ids)} '
                             f'extra={sorted(candidate_ids - inventory)}')
    if fixture['cases']['negativeControl'] not in inventory:
        raise ValueError('negative control is not in the candidate inventory')


def _field_missing(value) -> bool:
    return value is None


def _dimension_outcome(dimension: str, assertion: dict, expected: dict) -> str:
    if dimension == 'arguments':
        actual = (assertion.get('subject'), assertion.get('object'))
        wanted = (expected.get('subject'), expected.get('object'))
    elif dimension == 'qualifiers':
        actual = assertion.get('qualifiers')
        wanted = expected.get('qualifiers')
    else:
        actual = assertion.get(dimension)
        wanted = expected.get(dimension)
    if _field_missing(actual):
        return 'missing'
    if dimension == 'qualifiers' and isinstance(actual, list):
        return 'correct' if sorted(actual) == sorted(wanted) else 'wrong'
    return 'correct' if actual == wanted else 'wrong'


def evaluate_arm(fixture: dict, arm: dict) -> dict:
    by_candidate = {o['candidateId']: o for o in arm['outputs']}
    dimensions = {}
    for key, label in DIMENSIONS.items():
        counts = {'correct': 0, 'missing': 0, 'wrong': 0}
        for gold in fixture['gold']['assertions']:
            candidate_id = gold['candidateId']
            output = by_candidate.get(candidate_id)
            if output is None:
                counts['missing'] += 1
                continue
            counts[_dimension_outcome(key, output.get('assertion', {}), gold['expected'])] += 1
        total = sum(counts.values())
        dimensions[key] = {
            'label': label,
            **counts,
            'total': total,
            'score': rate(counts['correct'], total),
        }
    outputs = arm['outputs']
    valid_retained = sum(1 for o in outputs if o.get('validKey'))
    unsupported = sum(1 for o in outputs if not o.get('goldKey') and not o.get('validKey'))
    ontology_bias = any(o.get('ontologyIds') for o in outputs)
    fidelity = rate(sum(1 for o in outputs if o.get('evidenceValid')), len(outputs))
    return {
        'dimensions': dimensions,
        'validUnannotatedRetained': valid_retained,
        'unsupportedAssertions': unsupported,
        'ontologyDependentBias': ontology_bias,
        'sourceFidelity': fidelity,
        'evidenceValid': sum(1 for o in outputs if o.get('evidenceValid')),
        'evidenceTotal': len(outputs),
    }


def evaluate(fixture: dict) -> dict:
    validate_fixture(fixture)
    arms = {name: evaluate_arm(fixture, arm) for name, arm in sorted(fixture['arms'].items())}
    comparison = {}
    improvements, regressions, unchanged = [], [], []
    for key, label in DIMENSIONS.items():
        b = arms['B']['dimensions'][key]['correct']
        c = arms['C']['dimensions'][key]['correct']
        if c > b:
            improvements.append(key)
            status = 'IMPROVED'
        elif c < b:
            regressions.append(key)
            status = 'REGRESSED'
        else:
            unchanged.append(key)
            status = 'UNCHANGED'
        comparison[key] = {'label': label, 'B': b, 'C': c, 'delta': c - b, 'status': status}
    unsupported_increase = arms['C']['unsupportedAssertions'] - arms['B']['unsupportedAssertions']
    fidelity_loss = (arms['B']['sourceFidelity'] or 0) - (arms['C']['sourceFidelity'] or 0)
    if arms['C']['ontologyDependentBias'] and not arms['B']['ontologyDependentBias']:
        status = 'INCONCLUSIVE'
    elif improvements and not regressions and unsupported_increase <= 0 and fidelity_loss <= 0:
        status = 'STP_ADVANTAGE_SUPPORTED'
    elif not improvements and not regressions:
        status = 'NO_STP_ADVANTAGE'
    elif improvements and regressions:
        status = 'PARTIAL_WITH_REGRESSION'
    elif regressions:
        status = 'REGRESSION'
    else:
        status = 'INCONCLUSIVE'
    payload = {
        'experimentId': fixture['experimentId'],
        'evidenceClass': fixture['evidenceClass'],
        'goldId': fixture['gold']['goldId'],
        'goldScope': fixture['gold']['scope'],
        'candidateCount': len(fixture['candidateInventory']),
        'arms': arms,
        'dimensionComparison': comparison,
        'safeguards': {
            'unsupportedAssertionsB': arms['B']['unsupportedAssertions'],
            'unsupportedAssertionsC': arms['C']['unsupportedAssertions'],
            'unsupportedIncrease': unsupported_increase,
            'fidelityLoss': fidelity_loss,
            'ontologyDependentBiasB': arms['B']['ontologyDependentBias'],
            'ontologyDependentBiasC': arms['C']['ontologyDependentBias'],
        },
        'decision': {
            'status': status,
            'stpAdvantage': status == 'STP_ADVANTAGE_SUPPORTED',
            'improvements': improvements,
            'regressions': regressions,
            'unchanged': unchanged,
            'nullResultAcceptable': True,
            'modelEvaluationAuthorized': False,
        },
    }
    payload['determinism'] = {'checksum': sha256_text(canonical_json(payload))}
    return payload


def render_markdown(results: dict) -> str:
    lines = [
        f"# {results['experimentId']}",
        '',
        f"- Evidence class: `{results['evidenceClass']}`",
        f"- Gold: `{results['goldId']}` ({results['goldScope']})",
        f"- Results checksum: `{results['determinism']['checksum']}`",
        '',
        '| Dimension | B | C | Delta | Status |',
        '|---|---:|---:|---:|---|',
    ]
    for key, row in results['dimensionComparison'].items():
        lines.append(f"| {row['label']} | {row['B']} | {row['C']} | {row['delta']:+d} | {row['status']} |")
    safeguards = results['safeguards']
    decision = results['decision']
    lines += [
        '',
        '## Safeguards',
        '',
        f"- Unsupported assertions: B={safeguards['unsupportedAssertionsB']}, C={safeguards['unsupportedAssertionsC']}, "
        f"increase={safeguards['unsupportedIncrease']}",
        f"- Fidelity loss: {safeguards['fidelityLoss']}",
        f"- Ontology-dependent bias: B={safeguards['ontologyDependentBiasB']}, C={safeguards['ontologyDependentBiasC']}",
        f"- Valid-unannotated retained: B={results['arms']['B']['validUnannotatedRetained']}, "
        f"C={results['arms']['C']['validUnannotatedRetained']}",
        '',
        '## Decision',
        '',
        f"- Status: `{decision['status']}`",
        f"- STP advantage: `{str(decision['stpAdvantage']).lower()}`",
        f"- Improvements: {', '.join(decision['improvements']) or 'none'}",
        f"- Regressions: {', '.join(decision['regressions']) or 'none'}",
        f"- Null result acceptable: `{str(decision['nullResultAcceptable']).lower()}`",
        f"- Model evaluation authorized: `{str(decision['modelEvaluationAuthorized']).lower()}`",
        '',
    ]
    return '\n'.join(lines)


def write_results(root: Path, out: Path) -> dict:
    results = evaluate(load_fixture(root))
    out.mkdir(parents=True, exist_ok=True)
    json_text = json.dumps(results, indent=2, sort_keys=True) + '\n'
    markdown = render_markdown(results)
    (out / 'results.json').write_text(json_text)
    (out / 'results.md').write_text(markdown)
    checksums = {'results.json': sha256_text(json_text), 'results.md': sha256_text(markdown)}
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
