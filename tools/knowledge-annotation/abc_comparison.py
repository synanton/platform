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
OBSERVED_CASES = REQUIRED_CASES | {'validUnannotatedRetention', 'falseCandidateFiltering'}


def canonical_json(value) -> str:
    return json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False)


def sha256_text(value: str) -> str:
    return 'sha256:' + hashlib.sha256(value.encode('utf-8')).hexdigest()


def sha256_file(path: Path) -> str:
    return 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()


def rate(numerator: int, denominator: int) -> float:
    return round(numerator / denominator, 6) if denominator else 0.0


def measure_status(denominator: int) -> str:
    return 'MEASURED' if denominator else 'NOT_APPLICABLE'


def load_fixture(root: Path = DEFAULT_ROOT) -> dict:
    manifest = json.loads((root / 'manifest.json').read_text())
    for relative, expected in manifest['inputChecksums'].items():
        path = root / relative
        if not path.exists():
            path = REPO_ROOT / relative
        actual = sha256_file(path)
        if actual != expected:
            raise ValueError(f'input checksum mismatch for {relative}: {actual} != {expected}')
    return json.loads((root / manifest['fixture']).read_text())


def observed_failures(fixture: dict, arm: dict) -> set[str]:
    result = evaluate_arm(fixture, arm)
    failures = set()
    if result['realignment']['reExtractions'] > 0:
        failures.add('crossReleaseMapping')
    if result['validUnannotated']['retained'] < result['validUnannotated']['available']:
        failures.add('validUnannotatedRetention')
    if result['alignment']['conflictsPreserved'] < result['alignment']['conflictsTotal']:
        failures.add('sameReleaseConflict')
    if result['governance']['staleCorrect'] < result['governance']['staleExpected']:
        failures.add('derivedPremiseSuperseded')
    if result['executionHistory']['retained'] < result['executionHistory']['required']:
        failures.add('identicalReruns')
    required = fixture['cases']['compatibleAlternatives']['count']
    if not any(o.get('alignment', {}).get('compatibleAlternatives', 0) >= required
               for o in arm['semanticOutputs']):
        failures.add('compatibleAlternatives')
    if result['semantic']['falsePositives'] > 0:
        failures.add('falseCandidateFiltering')
    return failures


def validate_fixture(fixture: dict) -> None:
    if set(fixture['arms']) != {'A', 'B', 'C'}:
        raise ValueError('fixture must define exactly arms A, B, and C')
    missing = REQUIRED_CASES - set(fixture.get('cases', {}))
    if missing:
        raise ValueError(f'missing discriminating cases: {sorted(missing)}')
    occurrences = {o['occurrenceId'] for doc in fixture['documents'] for o in doc['occurrences']}
    inventory = {c['candidateId']: c for c in fixture['candidateInventory']}
    if not inventory:
        raise ValueError('candidate inventory is empty')
    for candidate in inventory.values():
        if candidate['occurrenceId'] not in occurrences:
            raise ValueError(f"candidate references unknown occurrence: {candidate['candidateId']}")
    for assertion in fixture['gold']['assertions'] + fixture['gold']['validUnannotated']:
        if not set(assertion['occurrenceIds']) <= occurrences:
            raise ValueError(f"Gold assertion references unknown occurrence: {assertion['assertionKey']}")
    for arm_name, arm in fixture['arms'].items():
        outputs = arm['semanticOutputs']
        excluded = arm.get('excludedCandidates', [])
        for output in outputs:
            candidate = inventory.get(output.get('candidateId'))
            if candidate is None:
                raise ValueError(f'{arm_name} output uses unknown candidate: {output.get("candidateId")}')
            if output['occurrenceId'] not in occurrences:
                raise ValueError(f'{arm_name} references unknown occurrence: {output["occurrenceId"]}')
            if output['occurrenceId'] != candidate['occurrenceId']:
                raise ValueError(f'{arm_name} output occurrence does not match its candidate')
        output_candidates = {o['candidateId'] for o in outputs}
        for exclusion in excluded:
            if exclusion.get('candidateId') not in inventory:
                raise ValueError(f'{arm_name} excludes unknown candidate: {exclusion.get("candidateId")}')
            if exclusion.get('candidateId') in output_candidates:
                raise ValueError(f'{arm_name} both outputs and excludes a candidate')
            if not exclusion.get('reason') or not exclusion.get('architecturalConstraint'):
                raise ValueError(f'{arm_name} exclusion lacks reason or constraint')
        covered = {o['candidateId'] for o in outputs} | {e['candidateId'] for e in excluded}
        if covered != set(inventory):
            raise ValueError(f'{arm_name} does not account for candidate inventory: '
                             f'missing={sorted(set(inventory) - covered)} extra={sorted(covered - set(inventory))}')
        claimed = {f['case'] for f in arm.get('failureAttribution', [])}
        if not claimed <= OBSERVED_CASES:
            raise ValueError(f'{arm_name} claims unknown failure attribution: {sorted(claimed - OBSERVED_CASES)}')
        if any(not f.get('constraint') for f in arm.get('failureAttribution', [])):
            raise ValueError(f'{arm_name} failure attribution lacks architectural constraint')
        observed = observed_failures(fixture, arm)
        if claimed != observed:
            raise ValueError(f'{arm_name} failure attribution mismatch: observed={sorted(observed)} '
                             f'claimed={sorted(claimed)}')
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
    false_positive_keys = {o['assertionKey'] for o in outputs
                           if not o.get('goldKey') and not o.get('validKey')}
    retained_valid = {o['validKey'] for o in outputs if o.get('validKey') in valid_by_key}
    accepted = [o for o in outputs if o.get('goldKey') in gold_by_key
                and o.get('alignment', {}).get('accepted')]
    correct_alignments = [o for o in accepted if
                          _alignment_matches(o['alignment'], gold_by_key[o['goldKey']]['expectedAlignment'])]
    entity_outputs = [o for o in outputs if o.get('entityResolution') not in (None, 'NOT_APPLICABLE')]
    conflicts = arm.get('conflicts', [])
    derived = arm.get('derivedFacts', [])
    stale_expected = [d for d in derived if d.get('expectedStatus') == 'STALE']
    executions = arm.get('executions', [])
    required_compat = fixture['cases']['compatibleAlternatives']['count']
    available_compat = max((o.get('alignment', {}).get('compatibleAlternatives', 0) for o in outputs),
                           default=0)
    tp, fp, fn = len(matched), len(false_positive_keys), len(gold_by_key) - len(matched)
    evidence_valid = sum(1 for o in outputs if o.get('evidenceValid'))
    relation_complete = sum(1 for o in outputs if o.get('relationComplete'))
    provenance_complete = sum(1 for o in outputs if o.get('provenanceComplete'))
    entity_total = len(entity_outputs)
    entity_correct = sum(1 for o in entity_outputs if o['entityResolution'] == 'CORRECT')
    conflicts_preserved = sum(1 for c in conflicts if c.get('preserved'))
    stale_correct = sum(1 for d in stale_expected if d.get('status') == 'STALE')
    history_retained = sum(1 for e in executions if e.get('histories', 0) >= e.get('runs', 0))
    return {
        'runStatus': 'RUN',
        'semantic': {
            'truePositives': tp, 'falsePositives': fp, 'falseNegatives': fn,
            'precision': rate(tp, tp + fp), 'recall': rate(tp, tp + fn),
            'precisionDenominator': tp + fp, 'recallDenominator': tp + fn,
            'precisionStatus': measure_status(tp + fp), 'recallStatus': measure_status(tp + fn),
        },
        'validUnannotated': {
            'available': len(valid_by_key), 'retained': len(retained_valid),
            'retentionRate': rate(len(retained_valid), len(valid_by_key)),
            'denominator': len(valid_by_key), 'status': measure_status(len(valid_by_key)),
        },
        'evidenceBinding': {
            'valid': evidence_valid, 'total': len(outputs),
            'validity': rate(evidence_valid, len(outputs)),
            'denominator': len(outputs), 'status': measure_status(len(outputs)),
        },
        'relationCompleteness': {
            'complete': relation_complete, 'total': len(outputs),
            'rate': rate(relation_complete, len(outputs)),
            'denominator': len(outputs), 'status': measure_status(len(outputs)),
        },
        'alignment': {
            'correct': len(correct_alignments), 'accepted': len(accepted),
            'precision': rate(len(correct_alignments), len(accepted)),
            'conflictsTotal': len(conflicts), 'conflictsPreserved': conflicts_preserved,
            'conflictPreservation': rate(conflicts_preserved, len(conflicts)),
            'compatibleAlternativesRequired': required_compat,
            'compatibleAlternativesAvailable': available_compat,
            'compatibilityPreservation': 1.0 if available_compat >= required_compat else 0.0,
            'denominator': len(accepted), 'status': measure_status(len(accepted)),
            'conflictStatus': measure_status(len(conflicts)),
        },
        'entityResolution': {
            'correct': entity_correct, 'total': entity_total,
            'quality': rate(entity_correct, entity_total),
            'denominator': entity_total, 'status': measure_status(entity_total),
        },
        'realignment': {
            'reExtractions': sum(o.get('realignment', {}).get('reExtractions', 0) for o in outputs),
            'informationLoss': sum(o.get('realignment', {}).get('informationLoss', 0) for o in outputs),
            'reExtractionFree': all(o.get('realignment', {}).get('reExtractions', 0) == 0 for o in outputs),
            'status': 'MEASURED',
        },
        'provenance': {
            'complete': provenance_complete, 'total': len(outputs),
            'completeness': rate(provenance_complete, len(outputs)),
            'denominator': len(outputs), 'status': measure_status(len(outputs)),
        },
        'governance': {
            'derivedFacts': len(derived), 'staleExpected': len(stale_expected),
            'staleCorrect': stale_correct,
            'staleCorrectness': rate(stale_correct, len(stale_expected)),
            'denominator': len(stale_expected), 'status': measure_status(len(stale_expected)),
        },
        'executionHistory': {
            'required': len(executions), 'retained': history_retained,
            'retentionRate': rate(history_retained, len(executions)),
            'denominator': len(executions), 'status': measure_status(len(executions)),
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
        ('Compatible-alternative preservation', 'alignment', 'compatibilityPreservation'),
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
