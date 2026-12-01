#!/usr/bin/env python3
"""Executable conformance reference for the Option C architecture (#1062)."""
from __future__ import annotations

import copy
import hashlib
import json
from collections import defaultdict


class ContractError(ValueError):
    pass


LIFECYCLE_TRANSITIONS = {
    'CANDIDATE': {'REVIEWED', 'REJECTED'},
    'REVIEWED': {'ACCEPTED', 'REJECTED', 'DISPUTED'},
    'ACCEPTED': {'DISPUTED', 'SUPERSEDED', 'RETRACTED'},
    'DISPUTED': {'ACCEPTED', 'REJECTED', 'SUPERSEDED'},
    'REJECTED': set(),
    'SUPERSEDED': set(),
    'RETRACTED': set(),
}
ALIGNMENT_STATUSES = {'CANDIDATE', 'ACCEPTED', 'REJECTED', 'DISPUTED', 'SUPERSEDED'}
EXECUTION_STATUSES = {'COMPLETED', 'FAILED', 'PARTIAL'}
COMPATIBILITY_RULE = 'property+direction+endpoint-classes'


def _digest(value) -> str:
    payload = json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=False)
    return 'sha256:' + hashlib.sha256(payload.encode('utf-8')).hexdigest()


def assertion_identity_payload(record: dict) -> dict:
    return {
        'sourceDocumentId': record['source']['documentId'],
        'sourceVersion': record['source']['sourceVersion'],
        'canonicalProjection': record['source']['canonicalProjection'],
        'sourceFormat': record['source']['sourceFormat'],
        'chunkId': record['source']['chunkId'],
        'evidence': {key: record['evidence'][key] for key in
                     ('quote', 'assertionSpan', 'subjectSpan', 'relationSpan', 'objectSpan')},
        'assertion': {key: record['assertion'][key] for key in
                      ('subject', 'relationPhrase', 'object', 'value', 'qualifiers',
                       'modality', 'polarity', 'attribution', 'uncertainty')},
    }


def assertion_id(record: dict) -> str:
    return 'syn:assertion:' + _digest(assertion_identity_payload(record))[len('sha256:'):]


def validate_assertion(record: dict) -> str:
    expected = assertion_id(record)
    if record.get('assertionId') != expected:
        raise ContractError('assertionId does not match identity-bearing content')
    if record.get('lifecycle', {}).get('status') not in LIFECYCLE_TRANSITIONS:
        raise ContractError('unknown assertion lifecycle state')
    for forbidden in ('ontologyRelease', 'alignmentId', 'entityId', 'factId'):
        if forbidden in record:
            raise ContractError(f'{forbidden} must not be part of an assertion')
    if record['evidence']['quote'] == '':
        raise ContractError('evidence quote is empty')
    return expected


def alignment_identity_payload(record: dict) -> dict:
    return {
        'assertionId': record['assertionId'],
        'ontologyRelease': record['ontologyRelease'],
        'stpRelease': record['stpRelease'],
        'alignmentRelease': record['alignmentRelease'],
        'alignmentPolicyVersion': record['alignmentPolicyVersion'],
        'interpretation': record['interpretation'],
    }


def alignment_id(record: dict) -> str:
    return 'syn:alignment:' + _digest(alignment_identity_payload(record))[len('sha256:'):]


def validate_alignment(record: dict) -> str:
    expected = alignment_id(record)
    if record.get('alignmentId') != expected:
        raise ContractError('alignmentId does not match identity-bearing content')
    if record.get('status') not in ALIGNMENT_STATUSES:
        raise ContractError('unknown alignment status')
    if record.get('compatibilityRule') != COMPATIBILITY_RULE:
        raise ContractError('alignment compatibility rule is missing or unsupported')
    executions = record.get('executions')
    if not isinstance(executions, list) or not executions:
        raise ContractError('alignment execution history is required')
    for execution in executions:
        if not execution.get('runId') or execution.get('status') not in EXECUTION_STATUSES:
            raise ContractError('alignment execution record is incomplete')
    if 'evidence' not in record or not record['evidence']:
        raise ContractError('alignment must carry evidence references')
    return expected


def append_lifecycle_event(record: dict, status: str, actor: str, reason: str,
                           replacement_assertion_id: str | None = None) -> dict:
    current = record['lifecycle']['status']
    if status not in LIFECYCLE_TRANSITIONS.get(current, set()):
        raise ContractError(f'illegal lifecycle transition: {current} -> {status}')
    result = copy.deepcopy(record)
    result['lifecycle']['status'] = status
    result['lifecycle'].setdefault('events', []).append({
        'from': current, 'to': status, 'actor': actor, 'reason': reason,
        'replacementAssertionId': replacement_assertion_id,
    })
    return result


def compatibility_key(alignment: dict) -> str:
    interpretation = alignment['interpretation']
    return json.dumps({
        'property': interpretation.get('property'),
        'direction': interpretation.get('direction'),
        'subjectClass': interpretation.get('subjectClass'),
        'objectClass': interpretation.get('objectClass'),
        'objectValue': interpretation.get('objectValue'),
        'constraints': interpretation.get('constraints', {}),
    }, sort_keys=True, separators=(',', ':'))


def append_alignment_execution(record: dict, execution: dict) -> dict:
    if execution.get('status') not in EXECUTION_STATUSES or not execution.get('runId'):
        raise ContractError('invalid alignment execution')
    result = copy.deepcopy(record)
    result.setdefault('executions', []).append(copy.deepcopy(execution))
    return result


def alignment_conflicts(alignments: list[dict]) -> list[tuple[str, str]]:
    groups = defaultdict(list)
    for alignment in alignments:
        if alignment.get('status') != 'ACCEPTED':
            continue
        key = (alignment['assertionId'],
               alignment['ontologyRelease']['releaseDigest'],
               alignment['alignmentPolicyVersion'])
        groups[key].append(alignment)
    conflicts = []
    for key, accepted in groups.items():
        if len({compatibility_key(a) for a in accepted}) > 1:
            conflicts.append((key[0], key[1]))
    return conflicts


def derived_fact_validity(fact: dict, assertions: dict[str, dict],
                          alignments: dict[str, dict]) -> dict:
    reasons = []
    for assertion_id_value in fact.get('premises', []):
        assertion = assertions.get(assertion_id_value)
        if assertion is None:
            reasons.append(f'unknown premise assertion: {assertion_id_value}')
        elif assertion['lifecycle']['status'] != 'ACCEPTED':
            reasons.append(f'premise assertion not accepted: {assertion_id_value}')
    alignment = alignments.get(fact.get('alignmentId'))
    if alignment is None:
        reasons.append('alignment missing')
    elif alignment['status'] != 'ACCEPTED':
        reasons.append('alignment not accepted')
    elif alignment['ontologyRelease'] != fact['ontologyRelease']:
        reasons.append('ontology release mismatch')
    elif alignment['alignmentRelease'] != fact['alignmentRelease']:
        reasons.append('alignment release mismatch')
    return {'status': 'VALID' if not reasons else 'STALE', 'reasons': reasons}


def validate_derived_fact(fact: dict, assertions: dict[str, dict],
                          alignments: dict[str, dict]) -> None:
    if not fact.get('ruleId') or not fact.get('premises'):
        raise ContractError('derived fact requires ruleId and premises')
    if not fact.get('evidence'):
        raise ContractError('derived fact requires evidence')
    for assertion_id_value in fact['premises']:
        assertion = assertions.get(assertion_id_value)
        if assertion is None:
            raise ContractError('derived premise assertion is unknown')
        if assertion['lifecycle']['status'] != 'ACCEPTED':
            raise ContractError('derived premise assertion is not accepted')
    validity = derived_fact_validity(fact, assertions, alignments)
    if validity['status'] != 'VALID':
        raise ContractError('; '.join(validity['reasons']))
