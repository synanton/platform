#!/usr/bin/env python3
"""Offline readiness gate for Luna prompt v2."""
from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parents[1] / 'knowledge-annotation'))
from diagnose_occurrence_enumeration import run as enum_run
from evidence_binder import EvidenceStatus, bind_contextual_mentions
from synthetic_occurrence_fixture import CHUNK, CHUNK_ID, TEXT, occurrence_complete_mentions
from surface_policy import (
    POLICY_VERSION, find_overlapping_positive, is_full_token_span,
    validate_exact_surface,
)
from gpu7_luna_experiment import ApprovalError, verify_v3_approval

PROMPT = Path('docs/research/external-models/occurrence-enumeration/occurrence-prompt-v2.txt')
SCHEMA = Path('tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-context-v1.schema.json')
EXPECTED_PROMPT_DIGEST = 'sha256:3dd9412bc9bbff63ea25e6002416a6872980bd21e63a58ab0247a0749dc79f63'
GOLD_DIGEST = 'sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916'


def digest(path: Path) -> str:
    return 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()


def occ(oid, surface, start, end, status='POSITIVE'):
    return {'occurrenceId': oid, 'surface': surface, 'producerTrack': 'LEXICAL',
            'annotationStatus': status, 'span': {'start': start, 'end': end}}


def run_gate() -> dict:
    checks = {}

    # Surface policy.
    text = 'Several nodes run. One message; several messages.'
    checks['full_token_nodes'] = is_full_token_span(text, 8, 13)
    checks['reject_singular_inside_plural'] = any(
        'full source token' in e for e in validate_exact_surface(text, 8, 12, 'node'))
    plural = text.index('messages')
    checks['reject_message_inside_messages'] = any(
        'full source token' in e for e in validate_exact_surface(
            text, plural, plural + len('message'), 'message'))
    checks['exact_unicode_no_normalization'] = bool(
        validate_exact_surface('café', 0, 4, 'cafe'))

    # Combined expression overlap.
    combined = occ('combined', 'Remote Procedure Call (RPC)', 0, 27)
    embedded = occ('embedded', 'RPC', 23, 26)
    later = occ('later', 'RPC', 45, 48)
    checks['combined_overlap_rejected'] = find_overlapping_positive(
        [combined, embedded, later]) == [('combined', 'embedded')]

    # Independent heading/body.
    heading = occ('heading', 'Raft', 4, 8)
    body = occ('body', 'Raft', 18, 22)
    checks['heading_body_independent'] = find_overlapping_positive([heading, body]) == []

    # Occurrence completeness controls.
    enum = enum_run()['variants']
    rep = enum['representative_only']
    complete = enum['occurrence_complete']
    checks['representative_under_enumerates'] = rep['candidateRecall'] < complete['candidateRecall']
    checks['complete_recall'] = complete['candidateRecall'] == 1.0
    checks['complete_additional_recall'] = complete['additionalOccurrenceRecall'] == 1.0
    checks['complete_type_accuracy'] = complete['typeAccuracyOnResolved'] == 1.0
    checks['complete_evidence_resolution'] = complete['evidenceResolutionRate'] == 1.0
    checks['complete_no_false_positives'] = complete['falsePositives'] == 0

    # Contextual binder behavior.
    bound = bind_contextual_mentions(TEXT, [CHUNK], CHUNK_ID, occurrence_complete_mentions())
    checks['binder_resolves_complete_fixture'] = all(
        item.evidence_status is EvidenceStatus.RESOLVED for item in bound)
    invalid = bind_contextual_mentions(
        TEXT, [CHUNK], CHUNK_ID,
        [__import__('evidence_binder').ModelMention('RPC', 'Concept', 0.9, 'not in source')])
    checks['binder_rejects_invalid_quote'] = invalid[0].evidence_status is EvidenceStatus.QUOTE_NOT_FOUND

    checks['prompt_digest_pinned'] = digest(PROMPT) == EXPECTED_PROMPT_DIGEST

    # Runner must fail closed without a matching durable approval artifact.
    try:
        verify_v3_approval(Path('/nonexistent/approval.yaml'), digest(PROMPT),
                           digest(SCHEMA), 'sha256:' + '0' * 64, GOLD_DIGEST)
        checks['approval_boundary_fails_closed'] = False
    except ApprovalError:
        checks['approval_boundary_fails_closed'] = True
    status = 'PASS' if all(checks.values()) else 'FAIL'
    return {
        'status': status,
        'providerCalls': 0,
        'checks': checks,
        'pins': {
            'promptDigest': digest(PROMPT),
            'schemaDigest': digest(SCHEMA),
            'surfacePolicyVersion': POLICY_VERSION,
            'goldDatasetDigest': GOLD_DIGEST,
            'evaluatorVersion': 'layered-occurrence-v1',
            'binderVersion': 'contextual-v1',
        },
        'synthetic': {
            'representative': rep,
            'occurrenceComplete': complete,
        },
    }


def main(argv=None):
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('--json', type=Path)
    parser.add_argument('--md', type=Path)
    args = parser.parse_args(argv)
    result = run_gate()
    if args.json:
        args.json.write_text(json.dumps(result, indent=2, sort_keys=True) + '\n')
    if args.md:
        lines = [
            '# Luna Prompt-v2 Offline Readiness Gate', '',
            f"**Status:** {result['status']}", '**Provider calls:** 0', '',
            '## Checks', '', '| Check | Result |', '|---|---|',
        ]
        for name, value in result['checks'].items():
            lines.append(f"| {name} | {value} |")
        lines += ['', '## Pins', '', '| Pin | Value |', '|---|---|']
        for name, value in result['pins'].items():
            lines.append(f"| {name} | `{value}` |")
        lines += ['', 'No inference, provider spend, GPU, K8S, V6-A/V6-B, or Gold mutation.']
        args.md.write_text('\n'.join(lines) + '\n')
    print(json.dumps({'status': result['status'], 'checks': result['checks'],
                      'pins': result['pins']}, indent=2, sort_keys=True))
    return 0 if result['status'] == 'PASS' else 1


if __name__ == '__main__':
    raise SystemExit(main())
