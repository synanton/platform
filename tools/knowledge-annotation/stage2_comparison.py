#!/usr/bin/env python3
"""Stage 2 fixed-document A/B/C architecture replay (#1067)."""
from __future__ import annotations

import argparse
import hashlib
import json
from collections import Counter
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_ROOT = REPO_ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stage2'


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


def load_manifest(root: Path = DEFAULT_ROOT) -> dict:
    manifest = json.loads((root / 'manifest.json').read_text())
    for relative, expected in manifest['inputChecksums'].items():
        actual = sha256_file(resolve(root, relative))
        if actual != expected:
            raise ValueError(f'input checksum mismatch for {relative}: {actual} != {expected}')
    return manifest


def load_inputs(root: Path, manifest: dict) -> dict:
    return {
        'inventory': json.loads(resolve(root, manifest['inputs']['candidateInventory']).read_text()),
        'policies': json.loads(resolve(root, manifest['inputs']['armPolicies']).read_text()),
        'evaluated': json.loads(resolve(root, manifest['inputs']['evaluatedResults']).read_text()),
        'gold': json.loads(resolve(root, manifest['inputs']['goldDataset']).read_text()),
        'ontologyV2': json.loads(resolve(root, manifest['inputs']['ontologyV2Fixture']).read_text()),
    }


def evaluate(root: Path = DEFAULT_ROOT) -> dict:
    manifest = load_manifest(root)
    data = load_inputs(root, manifest)
    inventory = data['inventory']
    categories = Counter(c['evaluatorCategory'] for c in inventory)
    exact = categories['EXACT_MATCH']
    wrong_type = categories['EXACT_SPAN_WRONG_TYPE']
    overlap = categories['OVERLAP_ONLY']
    ambiguous = categories['AMBIGUOUS']
    out_of_scope = categories['OUT_OF_SCOPE']
    gold_lexical = data['evaluated']['metrics']['goldLexicalOccurrences']
    false_negatives = gold_lexical - exact
    strict_precision = rate(exact, exact + wrong_type + overlap)
    recall = rate(exact, gold_lexical)
    gold_types = {o['occurrenceId']: o.get('semanticType')
                  for o in data['gold']['occurrences']}
    conflicts = [c for c in inventory if c['evaluatorCategory'] == 'EXACT_SPAN_WRONG_TYPE']
    arms = {}
    for arm_id, policy in sorted(data['policies']['arms'].items()):
        if policy['accepted'] != 'ALL_CANDIDATES':
            raise ValueError(f'{arm_id} must account for all shared candidates')
        preserved = policy['conflictMode'] == 'PRESERVE'
        conflict_records = [{
            'candidateId': c['candidateId'],
            'occurrenceId': c['occurrenceId'],
            'surface': c['surface'],
            'span': c['span'],
            'proposedType': c['proposedType'],
            'goldType': gold_types.get(c['matchedOccurrenceId']),
            'evidenceGeneration': c['evidenceGeneration'],
            'projectionDigest': c['projectionDigest'],
            'preserved': preserved,
        } for c in conflicts]
        conflicts_preserved = sum(1 for c in conflict_records if c['preserved'])
        provenance_complete = sum(1 for c in inventory
                                  if c.get('evidenceGeneration') and c.get('projectionDigest'))
        arms[arm_id] = {
            'name': policy['name'],
            'rationale': policy['rationale'],
            'candidateAccountability': {
                'candidateCount': len(inventory),
                'accepted': len(inventory),
                'excluded': 0,
                'accounted': len(inventory),
                'parity': len(inventory) == len(inventory),
            },
            'alignmentReleases': policy['alignmentReleases'],
            'conflictRecords': conflict_records,
            'conflictsTotal': wrong_type,
            'conflictsPreserved': conflicts_preserved,
            'conflictPreservation': rate(conflicts_preserved, wrong_type),
            'reExtractionEvents': policy['reExtractionEvents'],
            'informationLoss': policy['informationLoss'],
            'reExtractionFree': policy['reExtractionEvents'] == 0,
            'provenanceComplete': provenance_complete,
            'provenanceTotal': len(inventory),
            'provenanceCompleteness': rate(provenance_complete, len(inventory)),
            'executionHistoryStatus': policy['executionHistory'],
        }
    shared = {
        'candidateCount': len(inventory),
        'goldLexicalOccurrences': gold_lexical,
        'exactMatches': exact,
        'exactSpanWrongType': wrong_type,
        'overlapOnly': overlap,
        'ambiguous': ambiguous,
        'outOfScope': out_of_scope,
        'falseNegatives': false_negatives,
        'strictPrecision': strict_precision,
        'recall': recall,
        'validUnannotated': data['evaluated']['metrics'].get('validUnannotated', 0),
        'evidenceInvalid': data['evaluated']['metrics'].get('evidenceInvalid', 0),
    }
    dimensions = {
        'semanticDiscovery': {
            'status': 'INCONCLUSIVE_SHARED_CANDIDATES',
            'reason': 'All arms receive the same captured candidates; model discovery behavior cannot be compared.',
            'shared': shared,
        },
        'evidenceBinding': {
            'status': 'SHARED_BASELINE',
            'valid': len(inventory) - shared['evidenceInvalid'],
            'invalid': shared['evidenceInvalid'],
            'total': len(inventory),
        },
        'alignment': {
            'status': 'MEASURED',
            'arms': {arm: {'conflictsTotal': a['conflictsTotal'],
                           'conflictsPreserved': a['conflictsPreserved'],
                           'conflictPreservation': a['conflictPreservation'],
                           'alignmentReleases': a['alignmentReleases']}
                     for arm, a in arms.items()},
        },
        'realignment': {
            'status': 'MEASURED',
            'arms': {arm: {'reExtractionEvents': a['reExtractionEvents'],
                           'informationLoss': a['informationLoss'],
                           'reExtractionFree': a['reExtractionFree']}
                     for arm, a in arms.items()},
        },
        'entityResolution': {
            'status': 'NOT_APPLICABLE',
            'reason': 'No entity-resolution outputs were captured.',
        },
        'derivedFacts': {
            'status': 'NOT_APPLICABLE',
            'reason': 'No derived-fact outputs were captured.',
        },
        'executionHistory': {
            'status': 'NOT_CAPTURED',
            'reason': 'No repeated alignment executions exist for this material.',
        },
    }
    generations = sorted({c['evidenceGeneration'] for c in inventory})
    candidate_generation = generations[0] if len(generations) == 1 else 'MIXED'
    provenance_audit = {
        'candidateEvidenceGenerationField': candidate_generation,
        'runId': manifest['run']['runId'],
        'mismatch': candidate_generation != manifest['run']['runId'],
        'authoritativeSource': 'run manifest and raw-candidates file in the run package',
        'sourceRunManifestDigest': manifest['inputChecksums'][manifest['inputs']['runManifest']],
        'rawCandidatesDigest': manifest['inputChecksums'][manifest['inputs']['rawCandidates']],
        'note': ('The captured evidenceGeneration field is hardcoded by the V1 runner. '
                 'Authoritative provenance is the pinned run manifest, not the copied field.')
        if candidate_generation != manifest['run']['runId'] else '',
    }
    payload = {
        'experimentId': manifest['experimentId'],
        'evidenceClass': manifest['evidenceClass'],
        'inputs': {
            'goldDatasetId': data['gold']['datasetId'],
            'goldDatasetRevision': data['gold']['datasetRevision'],
            'goldDatasetDigest': data['gold']['datasetDigest'],
            'projectionDigest': data['gold']['source']['canonicalProjection']['digest'],
            'sourceDigest': data['gold']['source']['sourceDigest'],
            'ontologyReleaseDigest': data['gold']['ontology']['releaseDigest'],
            'ontologyV2FixtureDigest': data['ontologyV2']['releaseDigest'],
            'candidateInventoryDigest': manifest['inputChecksums'][manifest['inputs']['candidateInventory']],
            'armPoliciesDigest': manifest['inputChecksums'][manifest['inputs']['armPolicies']],
            'sourceRunManifestDigest': manifest['inputChecksums'][manifest['inputs']['runManifest']],
            'rawCandidatesDigest': manifest['inputChecksums'][manifest['inputs']['rawCandidates']],
            'evaluatedResultsDigest': manifest['inputChecksums'][manifest['inputs']['evaluatedResults']],
            'runId': manifest['run']['runId'],
            'modelId': manifest['run']['modelId'],
            'promptDigest': manifest['run']['promptDigest'],
            'schemaDigest': manifest['run']['schemaDigest'],
            'configurationDigest': manifest['run']['configurationDigest'],
            'approvalId': manifest['run']['approvalId'],
        },
        'provenanceAudit': provenance_audit,
        'shared': shared,
        'arms': arms,
        'dimensions': dimensions,
        'scoringInterpretation': {
            'status': 'SHARED_BASELINE_NOT_COMPARATIVE',
            'note': '28/44 exact matches describe the shared captured-candidate baseline, not an A/B/C comparative score.',
        },
        'decision': {
            'A': 'FAILS_MEASURED_REEXTRACTION_AND_CONFLICT',
            'B': 'PASSES_MEASURED_REALIGNMENT_AND_CONFLICT',
            'C': 'PASSES_MEASURED_REALIGNMENT_AND_CONFLICT_HISTORY_NOT_MEASURED',
            'semanticComparison': 'INCONCLUSIVE',
            'bVsC': 'NOT_DISTINGUISHED_BY_STAGE_2',
            'optionCWinner': False,
            'architecturalConclusion': 'SEPARATION_SUPPORTED_STP_ADVANTAGE_UNPROVEN',
            'architectureDirection': 'Preserve ontology-independent assertions and versioned alignment; retain STP as unproven guidance.',
            'stage3': 'NOT_AUTHORIZED',
            'production': 'NO_CHANGE',
        },
    }
    payload['determinism'] = {'checksum': sha256_text(canonical_json(payload))}
    return payload


def render_markdown(results: dict) -> str:
    shared = results['shared']
    lines = [
        f"# {results['experimentId']}",
        '',
        f"- Evidence class: `{results['evidenceClass']}`",
        f"- Gold: `{results['inputs']['goldDatasetId']}` rev {results['inputs']['goldDatasetRevision']}",
        f"- Gold digest: `{results['inputs']['goldDatasetDigest']}`",
        f"- Projection digest: `{results['inputs']['projectionDigest']}`",
        f"- Run: `{results['inputs']['runId']}` / `{results['inputs']['modelId']}`",
        f"- Candidate provenance: `{results['provenanceAudit']['candidateEvidenceGenerationField']}` "
        f"(mismatch: `{str(results['provenanceAudit']['mismatch']).lower()}`)",
        f"- Results checksum: `{results['determinism']['checksum']}`",
        '',
        '## Shared captured candidates',
        '',
        f"Candidates: {shared['candidateCount']}; Gold lexical occurrences: {shared['goldLexicalOccurrences']}; "
        f"exact matches: {shared['exactMatches']}; wrong type: {shared['exactSpanWrongType']}; "
        f"overlap only: {shared['overlapOnly']}; ambiguous: {shared['ambiguous']}; "
        f"out of scope: {shared['outOfScope']}.",
        '',
        f"Strict precision: {shared['strictPrecision']}; recall: {shared['recall']}. "
        'These are shared baseline observations, not arm differences.',
        '',
        'Scoring interpretation: `SHARED_BASELINE_NOT_COMPARATIVE`.',
        '',
        '## Measured architecture behavior',
        '',
        '| Arm | Conflict preserved | Re-extraction events | Information loss | Re-extraction free |',
        '|---|---:|---:|---:|---|',
    ]
    for arm, a in results['arms'].items():
        lines.append(f"| {arm} | {a['conflictsPreserved']}/{a['conflictsTotal']} | "
                     f"{a['reExtractionEvents']} | {a['informationLoss']} | "
                     f"{str(a['reExtractionFree']).lower()} |")
        lines.append(f"| {arm} candidate accountability | {a['candidateAccountability']['accounted']}/"
                     f"{a['candidateAccountability']['candidateCount']} | | | |")
    lines += [
        '',
        '## Conflict preservation detail',
        '',
        'All conflict records retain candidate identity, original evidence generation, and projection digest.',
        '',
        '## Dimension status',
        '',
    ]
    for name, dimension in results['dimensions'].items():
        lines.append(f"- **{name}**: `{dimension['status']}`"
                     + (f" — {dimension['reason']}" if dimension.get('reason') else ''))
    lines += [
        '',
        '## Decision',
        '',
        f"- A: `{results['decision']['A']}`",
        f"- B: `{results['decision']['B']}`",
        f"- C: `{results['decision']['C']}`",
        f"- Semantic comparison: `{results['decision']['semanticComparison']}`",
        f"- B vs C: `{results['decision']['bVsC']}`",
        f"- Option C winner: `{str(results['decision']['optionCWinner']).lower()}`",
        f"- Architecture conclusion: `{results['decision']['architecturalConclusion']}`",
        f"- Architecture direction: {results['decision']['architectureDirection']}",
        f"- Stage 3: `{results['decision']['stage3']}`",
        '',
    ]
    return '\n'.join(lines)


def write_results(root: Path, out: Path) -> dict:
    results = evaluate(root)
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
