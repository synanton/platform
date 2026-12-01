#!/usr/bin/env python3
"""Diagnose and calibrate STP over-constraint from the B-versus-C baseline (#1073)."""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from stp_comparison import (
    DIMENSIONS, _dimension_outcome, canonical_json, rate, sha256_file,
    sha256_text, REPO_ROOT,
)

DEFAULT_ROOT = REPO_ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stp-calibration'
REQUIRED_RULES = {
    'STP-HARD-EVIDENCE-EXACT', 'STP-HARD-ARGUMENT-ROLE',
    'STP-HARD-COORDINATION-PRESERVE', 'STP-HARD-MODAL-VALUE',
    'STP-HARD-ATTRIBUTION', 'STP-HARD-TEMPORAL', 'STP-HARD-QUALIFIER',
    'STP-SOFT-SINGULAR-PREFERENCE', 'STP-SOFT-EARLIER-MENTION',
}


def resolve(root: Path, relative: str) -> Path:
    path = root / relative
    return path if path.exists() else REPO_ROOT / relative


def load_inputs(root: Path = DEFAULT_ROOT) -> tuple[dict, dict, dict]:
    manifest = json.loads((root / 'manifest.json').read_text())
    for relative, expected in manifest['inputChecksums'].items():
        actual = sha256_file(resolve(root, relative))
        if actual != expected:
            raise ValueError(f'input checksum mismatch for {relative}: {actual} != {expected}')
    fixture = json.loads((root / manifest['fixture']).read_text())
    rules = json.loads((root / manifest['rules']).read_text())
    return fixture, rules, manifest


def _rule_map(rules: dict) -> dict:
    return {rule['ruleId']: rule for rule in rules['rules']}


def validate_fixture(fixture: dict, rules: dict) -> None:
    if set(fixture['arms']) != {'B', 'C-baseline', 'C-calibrated'}:
        raise ValueError('fixture must define B, C-baseline, and C-calibrated')
    inventory = {c['candidateId'] for c in fixture['candidateInventory']}
    for arm_name, arm in fixture['arms'].items():
        candidate_ids = {o['candidateId'] for o in arm['outputs']}
        if candidate_ids != inventory:
            raise ValueError(f'{arm_name} candidate parity failed: missing={sorted(inventory - candidate_ids)} '
                             f'extra={sorted(candidate_ids - inventory)}')
    rule_map = _rule_map(rules)
    missing = REQUIRED_RULES - set(rule_map)
    if missing:
        raise ValueError(f'missing calibration rules: {sorted(missing)}')
    retired = rule_map['STP-ARG-CARDINALITY-ONE']
    if retired.get('active') or retired.get('class') != 'HARD' or retired.get('status') != 'RETIRED':
        raise ValueError('STP-ARG-CARDINALITY-ONE must be an inactive retired hard rule')
    roles = {rule['class'] for rule in rules['rules']}
    if not {'HARD', 'SOFT'} <= roles:
        raise ValueError('rule catalog must separate HARD and SOFT rules')
    coordination = rule_map['STP-HARD-COORDINATION-PRESERVE']
    singular = rule_map['STP-SOFT-SINGULAR-PREFERENCE']
    contradiction = rule_map['STP-HARD-CONTRADICTION-DISPUTE']
    if coordination['precedence'] <= singular['precedence']:
        raise ValueError('hard coordination must outrank singular preference')
    if 'STP-SOFT-SINGULAR-PREFERENCE' not in coordination.get('overrides', []):
        raise ValueError('hard coordination must explicitly override singular preference')
    if not singular.get('cannotOverrideHard'):
        raise ValueError('soft singular preference must be marked unable to override hard rules')
    if contradiction['precedence'] <= coordination['precedence']:
        raise ValueError('contradiction rule must outrank coordination preservation')
    scope = fixture['cases']['coordinationScope']
    if not coordination.get('scope', {}).get('requiresExplicitSourceSupport'):
        raise ValueError('coordination rule must require explicit source support')
    if coordination['scope'].get('requiresCompatible') is not True:
        raise ValueError('coordination rule must require compatible alternatives')
    if set(coordination['scope'].get('allowedMarkers', [])) != set(scope['allowedMarkers']):
        raise ValueError('coordination markers do not match the fixture scope')
    regression = fixture['cases']['regression']
    baseline = {o['candidateId']: o for o in fixture['arms']['C-baseline']['outputs']}[regression['candidateId']]
    calibrated = {o['candidateId']: o for o in fixture['arms']['C-calibrated']['outputs']}[regression['candidateId']]
    expected = {g['candidateId']: g['expected'] for g in fixture['gold']['assertions']}[regression['candidateId']]
    if _dimension_outcome('arguments', baseline['assertion'], expected) != 'wrong':
        raise ValueError('baseline regression candidate does not reproduce the argument-role failure')
    if _dimension_outcome('arguments', calibrated['assertion'], expected) != 'correct':
        raise ValueError('calibration does not repair the argument-role regression')
    if regression['baselineRule'] not in baseline.get('ruleAttribution', {}).values():
        raise ValueError('baseline regression is not attributed to the over-constraining rule')
    if regression['expectedCalibratedRule'] not in calibrated.get('ruleAttribution', {}).values():
        raise ValueError('calibration does not apply the coordination-preserving rule')
    unresolved = fixture['cases']['unresolved']
    unresolved_baseline = {o['candidateId']: o for o in fixture['arms']['C-baseline']['outputs']}[unresolved['candidateId']]
    unresolved_calibrated = {o['candidateId']: o for o in fixture['arms']['C-calibrated']['outputs']}[unresolved['candidateId']]
    if unresolved_baseline.get('interpretationStatus') == unresolved['expectedStatus']:
        raise ValueError('baseline should not preserve the unresolved interpretation')
    if unresolved_calibrated.get('interpretationStatus') != unresolved['expectedStatus']:
        raise ValueError('calibration must preserve the unresolved interpretation')
    contradiction_case = fixture['cases']['contradiction']
    contradiction_output = {o['candidateId']: o for o in fixture['arms']['C-calibrated']['outputs']}[contradiction_case['candidateId']]
    if contradiction_output.get('interpretationStatus') != contradiction_case['expectedStatus']:
        raise ValueError('calibration must mark contradictory coordination as CONTRADICTION')
    inventory = {c['candidateId']: c for c in fixture['candidateInventory']}
    allowed_markers = set(scope['allowedMarkers'])
    for output in fixture['arms']['C-calibrated']['outputs']:
        candidate = inventory[output['candidateId']]
        for rule_id in output.get('ruleAttribution', {}).values():
            if rule_id == 'STP-ARG-CARDINALITY-ONE':
                raise ValueError('calibrated output reintroduced the retired cardinality rule')
            if rule_id == coordination['ruleId']:
                coordination_data = candidate.get('coordination', {})
                if not (coordination_data.get('explicit') and coordination_data.get('sourceSupported')
                        and coordination_data.get('compatible') is True
                        and coordination_data.get('marker') in allowed_markers):
                    raise ValueError(f'{output["candidateId"]} applies coordination outside explicit compatible scope')
            if rule_id == contradiction['ruleId']:
                if candidate.get('coordination', {}).get('compatible') is not False:
                    raise ValueError(f'{output["candidateId"]} applies contradiction rule outside contradictory scope')


def score_arm(fixture: dict, arm: dict) -> dict:
    by_candidate = {o['candidateId']: o for o in arm['outputs']}
    dimensions = {}
    for key, label in DIMENSIONS.items():
        counts = {'correct': 0, 'missing': 0, 'wrong': 0}
        for gold in fixture['gold']['assertions']:
            output = by_candidate.get(gold['candidateId'])
            if output is None:
                counts['missing'] += 1
                continue
            counts[_dimension_outcome(key, output.get('assertion', {}), gold['expected'])] += 1
        total = sum(counts.values())
        dimensions[key] = {'label': label, **counts, 'total': total,
                           'score': rate(counts['correct'], total)}
    outputs = arm['outputs']
    unresolved = [g for g in fixture['gold']['assertions']
                  if g['expected'].get('interpretationStatus') == 'UNRESOLVED']
    unresolved_preserved = sum(1 for g in unresolved
                               if by_candidate.get(g['candidateId'], {}).get('interpretationStatus') == 'UNRESOLVED')
    contradictions = [g for g in fixture['gold']['assertions']
                      if g['expected'].get('interpretationStatus') == 'CONTRADICTION']
    contradiction_preserved = sum(1 for g in contradictions
                                  if by_candidate.get(g['candidateId'], {}).get('interpretationStatus') == 'CONTRADICTION')
    valid_retained = sum(1 for o in outputs if o.get('validKey'))
    return {
        'dimensions': dimensions,
        'validUnannotatedRetained': valid_retained,
        'unsupportedAssertions': sum(1 for o in outputs if not o.get('goldKey') and not o.get('validKey')),
        'ontologyDependentBias': any(o.get('ontologyIds') for o in outputs),
        'sourceFidelity': rate(sum(1 for o in outputs if o.get('evidenceValid')), len(outputs)),
        'unresolvedExpected': len(unresolved),
        'unresolvedPreserved': unresolved_preserved,
        'unresolvedPreservation': rate(unresolved_preserved, len(unresolved)),
        'contradictionExpected': len(contradictions),
        'contradictionPreserved': contradiction_preserved,
        'contradictionPreservation': rate(contradiction_preserved, len(contradictions)),
    }


def _compare(arms: dict) -> tuple[dict, list[str], list[str], list[str]]:
    comparison = {}
    improvements, regressions, unchanged = [], [], []
    for key, label in DIMENSIONS.items():
        b = arms['B']['dimensions'][key]['correct']
        c = arms['C-calibrated']['dimensions'][key]['correct']
        if c > b:
            improvements.append(key)
            status = 'IMPROVED'
        elif c < b:
            regressions.append(key)
            status = 'REGRESSED'
        else:
            unchanged.append(key)
            status = 'UNCHANGED'
        comparison[key] = {'label': label, 'B': b, 'C-calibrated': c, 'delta': c - b, 'status': status}
    return comparison, improvements, regressions, unchanged


def validate_attribution(fixture: dict, rules: dict, improvements: list[str]) -> None:
    rule_map = _rule_map(rules)
    baseline = {o['candidateId']: o for o in fixture['arms']['B']['outputs']}
    calibrated = {o['candidateId']: o for o in fixture['arms']['C-calibrated']['outputs']}
    for gold in fixture['gold']['assertions']:
        candidate_id = gold['candidateId']
        output = calibrated[candidate_id]
        expected = gold['expected']
        for key in improvements:
            if _dimension_outcome(key, baseline[candidate_id]['assertion'], expected) == 'correct':
                continue
            if _dimension_outcome(key, output['assertion'], expected) != 'correct':
                continue
            attributed = output.get('ruleAttribution', {})
            field = 'object' if key == 'arguments' else key
            rule_id = attributed.get(field)
            if not rule_id or rule_id not in rule_map:
                raise ValueError(f'{candidate_id} improvement {key} lacks a cataloged rule attribution')
            if not rule_map[rule_id].get('active'):
                raise ValueError(f'{candidate_id} improvement {key} uses inactive rule {rule_id}')


def evaluate(fixture: dict, rules: dict) -> dict:
    validate_fixture(fixture, rules)
    rule_map = _rule_map(rules)
    arms = {name: score_arm(fixture, arm) for name, arm in fixture['arms'].items()}
    comparison, improvements, regressions, unchanged = _compare(arms)
    validate_attribution(fixture, rules, improvements)
    safeguards = {
        'unsupportedIncrease': arms['C-calibrated']['unsupportedAssertions'] - arms['B']['unsupportedAssertions'],
        'fidelityLoss': (arms['B']['sourceFidelity'] or 0) - (arms['C-calibrated']['sourceFidelity'] or 0),
        'ontologyDependentBiasB': arms['B']['ontologyDependentBias'],
        'ontologyDependentBiasC': arms['C-calibrated']['ontologyDependentBias'],
    }
    calibrated_ok = (not regressions and improvements and safeguards['unsupportedIncrease'] <= 0
                     and safeguards['fidelityLoss'] <= 0
                     and not safeguards['ontologyDependentBiasC']
                     and arms['C-calibrated']['unresolvedPreserved'] == arms['C-calibrated']['unresolvedExpected']
                     and arms['C-calibrated']['contradictionPreserved'] == arms['C-calibrated']['contradictionExpected'])
    payload = {
        'experimentId': fixture['experimentId'],
        'evidenceClass': fixture['evidenceClass'],
        'arms': arms,
        'dimensionComparison': comparison,
        'diagnosis': {
            'candidateId': fixture['cases']['regression']['candidateId'],
            'overConstrainingRule': fixture['cases']['regression']['baselineRule'],
            'ruleStatus': 'RETIRED',
            'calibratedRule': fixture['cases']['regression']['expectedCalibratedRule'],
            'baselineArgumentOutcome': 'wrong',
            'calibratedArgumentOutcome': 'correct',
            'regressionResolved': True,
            'reintroducedCardinalityRule': False,
            'coordinationPrecedence': rule_map['STP-HARD-COORDINATION-PRESERVE']['precedence'],
            'singularPrecedence': rule_map['STP-SOFT-SINGULAR-PREFERENCE']['precedence'],
            'unresolvedCandidate': fixture['cases']['unresolved']['candidateId'],
            'calibratedUnresolvedStatus': fixture['cases']['unresolved']['expectedStatus'],
            'contradictionCandidate': fixture['cases']['contradiction']['candidateId'],
            'calibratedContradictionStatus': fixture['cases']['contradiction']['expectedStatus'],
        },
        'safeguards': safeguards,
        'decision': {
            'baselineStatus': 'PARTIAL_WITH_REGRESSION',
            'calibratedStatus': 'CALIBRATED_NO_REGRESSION_FIXTURE_ONLY' if calibrated_ok else 'CALIBRATION_FAILED',
            'improvedDimensions': improvements,
            'regressions': regressions,
            'unchanged': unchanged,
            'stpAdvantageStillUnproven': True,
            'modelEvaluationAuthorized': False,
            'productionChangeAuthorized': False,
        },
    }
    payload['determinism'] = {'checksum': sha256_text(canonical_json(payload))}
    return payload


def render_markdown(results: dict) -> str:
    lines = [
        f"# {results['experimentId']}",
        '',
        f"- Evidence class: `{results['evidenceClass']}`",
        f"- Results checksum: `{results['determinism']['checksum']}`",
        '',
        '## Diagnosis',
        '',
        f"- Candidate: `{results['diagnosis']['candidateId']}`",
        f"- Over-constraining rule: `{results['diagnosis']['overConstrainingRule']}` ({results['diagnosis']['ruleStatus']})",
        f"- Calibrated rule: `{results['diagnosis']['calibratedRule']}`",
        f"- Argument outcome: baseline `{results['diagnosis']['baselineArgumentOutcome']}` → calibrated "
        f"`{results['diagnosis']['calibratedArgumentOutcome']}`",
        f"- Unresolved preservation: `{results['diagnosis']['calibratedUnresolvedStatus']}`",
        '',
        '| Dimension | B | C-calibrated | Delta | Status |',
        '|---|---:|---:|---:|---|',
    ]
    for key, row in results['dimensionComparison'].items():
        lines.append(f"| {row['label']} | {row['B']} | {row['C-calibrated']} | "
                     f"{row['delta']:+d} | {row['status']} |")
    decision = results['decision']
    lines += [
        '',
        '## Decision',
        '',
        f"- Baseline: `{decision['baselineStatus']}`",
        f"- Calibrated: `{decision['calibratedStatus']}`",
        f"- Improvements: {', '.join(decision['improvedDimensions']) or 'none'}",
        f"- Regressions: {', '.join(decision['regressions']) or 'none'}",
        f"- STP advantage still unproven: `{str(decision['stpAdvantageStillUnproven']).lower()}`",
        f"- Model evaluation authorized: `{str(decision['modelEvaluationAuthorized']).lower()}`",
        '',
    ]
    return '\n'.join(lines)


def write_results(root: Path, out: Path) -> dict:
    fixture, rules, _ = load_inputs(root)
    results = evaluate(fixture, rules)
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
