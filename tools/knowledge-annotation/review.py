#!/usr/bin/env python3
"""Review/adjudication workflow for knowledge-annotation-v1 datasets.

Candidate generation and human adjudication stay separate. Decisions are logged,
disagreements are preserved, and only explicit human adjudication produces an
ADJUDICATED revision.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from validate_gold_v2 import AnnotationError, dataset_digest, validate_dataset

STATUSES = {'POSITIVE', 'NEGATIVE', 'AMBIGUOUS', 'OUT_OF_SCOPE'}


class ReviewError(ValueError):
    pass


def _placeholder(value: str) -> bool:
    upper = value.upper()
    return upper.startswith('REPLACE_') or 'PLACEHOLDER' in upper


def build_queue(dataset: dict) -> dict:
    validate_dataset(dataset)
    queue = []
    for occurrence in dataset['occurrences']:
        if occurrence['reviewStatus'] == 'HUMAN_ADJUDICATED':
            continue
        queue.append({
            'occurrenceId': occurrence['occurrenceId'],
            'surface': occurrence['surface'],
            'semanticType': occurrence['semanticType'],
            'producerTrack': occurrence['producerTrack'],
            'span': occurrence['span'],
            'annotationStatus': occurrence['annotationStatus'],
            'reviewStatus': occurrence['reviewStatus'],
            'canonicalIdentity': occurrence['canonicalIdentity'],
            'evidence': occurrence['evidence'],
            'provenance': occurrence['provenance'],
            'notes': occurrence.get('notes', ''),
        })
    return {
        'schemaVersion': 'knowledge-annotation-review-queue-v1',
        'datasetId': dataset['datasetId'],
        'datasetRevision': dataset['datasetRevision'],
        'datasetDigest': dataset['datasetDigest'],
        'datasetStatus': dataset['datasetStatus'],
        'queueCount': len(queue),
        'queue': queue,
    }


def apply_decisions(dataset: dict, decisions_doc: dict) -> dict:
    validate_dataset(dataset)
    session = decisions_doc.get('reviewSession')
    if not isinstance(session, dict):
        raise ReviewError('reviewSession must be an object')
    for field in ['sessionId', 'reviewer', 'reviewedAt', 'policyVersion']:
        if not isinstance(session.get(field), str) or not session[field].strip():
            raise ReviewError(f'reviewSession: missing {field}')
    for field in ['reviewer', 'reviewedAt']:
        if _placeholder(session[field]):
            raise ReviewError(f'reviewSession: replace {field} placeholder before adjudication')
    document_type = decisions_doc.get('documentType', '')
    if isinstance(document_type, str) and any(marker in document_type.upper() for marker in (
            'AI_PROPOSED', 'NOT_HUMAN', 'REVIEW_REQUIRED', 'NOT_ADJUDICATED')):
        raise ReviewError('document is not a human adjudication document')
    current_revision = dataset['datasetRevision']
    target_revision = decisions_doc.get('targetDatasetRevision')
    if target_revision is None:
        next_revision = current_revision + 1
    else:
        if not isinstance(target_revision, int) or target_revision < current_revision:
            raise ReviewError('targetDatasetRevision must be >= current datasetRevision')
        if target_revision > current_revision + 1:
            raise ReviewError('targetDatasetRevision may advance by at most one revision')
        if target_revision == current_revision:
            if dataset['datasetStatus'] != 'CANDIDATE' or not dataset.get('previousDatasetDigest'):
                raise ReviewError('finalizing the current revision requires a CANDIDATE draft with lineage')
        next_revision = target_revision
    decisions = decisions_doc.get('decisions')
    if not isinstance(decisions, list) or not decisions:
        raise ReviewError('decisions must be a non-empty array')
    resolutions = decisions_doc.get('resolutions', {})
    if not isinstance(resolutions, dict):
        raise ReviewError('resolutions must be an object')

    occurrence_ids = {o['occurrenceId'] for o in dataset['occurrences']}
    adjudicated_existing = {
        o['occurrenceId'] for o in dataset['occurrences']
        if o['reviewStatus'] == 'HUMAN_ADJUDICATED' and o['annotationStatus'] in STATUSES
    }
    grouped = {}
    normalized = []
    for index, decision in enumerate(decisions):
        if not isinstance(decision, dict):
            raise ReviewError(f'decisions[{index}]: must be an object')
        for field in ['occurrenceId', 'annotationStatus']:
            if not isinstance(decision.get(field), str) or not decision[field].strip():
                raise ReviewError(f'decisions[{index}]: missing {field}')
        if decision['occurrenceId'] not in occurrence_ids:
            raise ReviewError(f'decisions[{index}]: unknown occurrenceId')
        if decision['annotationStatus'] not in STATUSES:
            raise ReviewError(f'decisions[{index}]: invalid annotationStatus')
        decision_id = decision.get('decisionId', f'decision-{index + 1}')
        entry = {
            'decisionId': decision_id,
            'occurrenceId': decision['occurrenceId'],
            'annotationStatus': decision['annotationStatus'],
            'reviewer': decision.get('reviewer', session['reviewer']),
            'reviewedAt': decision.get('reviewedAt', session['reviewedAt']),
            'notes': decision.get('notes', ''),
        }
        for field in ['reviewer', 'reviewedAt']:
            if _placeholder(entry[field]):
                raise ReviewError(f'decisions[{index}]: replace {field} placeholder')
        for field in ['rationale', 'sourceContext']:
            if field in decision:
                if not isinstance(decision[field], str):
                    raise ReviewError(f'decisions[{index}]: {field} must be a string')
                entry[field] = decision[field]
        grouped.setdefault(entry['occurrenceId'], []).append(entry)
        normalized.append(entry)

    chosen = {}
    unresolved = []
    for occurrence_id, entries in grouped.items():
        if len(entries) == 1:
            chosen[occurrence_id] = entries[0]
            continue
        resolution = resolutions.get(occurrence_id)
        if not resolution:
            unresolved.append(occurrence_id)
            continue
        selected = [entry for entry in entries if entry['decisionId'] == resolution]
        if len(selected) != 1:
            raise ReviewError(f'resolutions[{occurrence_id}]: must identify exactly one decisionId')
        chosen[occurrence_id] = selected[0]
    if unresolved:
        raise ReviewError('unresolved disagreements: ' + ', '.join(sorted(unresolved)))

    missing = sorted((occurrence_ids - set(chosen)) - adjudicated_existing)
    if missing:
        raise ReviewError('unreviewed occurrences: ' + ', '.join(missing))
    carried_forward = sorted(adjudicated_existing - set(chosen))

    result = json.loads(json.dumps(dataset))
    result['datasetStatus'] = 'ADJUDICATED'
    result['datasetRevision'] = next_revision
    result['previousDatasetDigest'] = dataset['datasetDigest']
    result['reviewSession'] = {
        'sessionId': session['sessionId'],
        'reviewer': session['reviewer'],
        'reviewedAt': session['reviewedAt'],
        'policyVersion': session['policyVersion'],
        'targetDatasetRevision': next_revision,
        'carriedForwardFromDigest': dataset['datasetDigest'],
        'carriedForwardCount': len(carried_forward),
        'carriedForwardOccurrenceIds': carried_forward,
        'decisionLog': [
            {**entry, 'selected': chosen[entry['occurrenceId']]['decisionId'] == entry['decisionId']}
            for entry in normalized
        ],
    }
    for occurrence in result['occurrences']:
        decision = chosen.get(occurrence['occurrenceId'])
        if decision is None:
            continue
        occurrence['annotationStatus'] = decision['annotationStatus']
        occurrence['reviewStatus'] = 'HUMAN_ADJUDICATED'
        occurrence['provenance']['reviewer'] = decision['reviewer']
        occurrence['provenance']['reviewedAt'] = decision['reviewedAt']
        if decision['notes']:
            occurrence['notes'] = decision['notes']
    _assert_no_overlapping_positive_lexical(result)
    result['datasetDigest'] = dataset_digest(result)
    try:
        validate_dataset(result)
    except AnnotationError as error:
        raise ReviewError(str(error)) from error
    return result


def _assert_no_overlapping_positive_lexical(dataset: dict) -> None:
    positives = sorted(
        (o for o in dataset['occurrences']
         if o['producerTrack'] == 'LEXICAL' and o['annotationStatus'] == 'POSITIVE'),
        key=lambda o: (o['span']['start'], o['span']['end'], o['occurrenceId']))
    for index, first in enumerate(positives):
        for second in positives[index + 1:]:
            if second['span']['start'] >= first['span']['end']:
                break
            raise ReviewError(
                'overlapping positive lexical occurrences: '
                f"{first['occurrenceId']} ({first['surface']!r}, "
                f"{first['span']['start']}-{first['span']['end']}) overlaps "
                f"{second['occurrenceId']} ({second['surface']!r}, "
                f"{second['span']['start']}-{second['span']['end']})")


def main(argv=None):
    parser = argparse.ArgumentParser(description='Review and adjudicate Gold v2 datasets')
    sub = parser.add_subparsers(dest='command', required=True)
    queue = sub.add_parser('queue')
    queue.add_argument('dataset', type=Path)
    queue.add_argument('--out', type=Path)
    apply = sub.add_parser('apply')
    apply.add_argument('dataset', type=Path)
    apply.add_argument('decisions', type=Path)
    apply.add_argument('--out', type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        dataset = json.loads(args.dataset.read_text())
        if args.command == 'queue':
            result = build_queue(dataset)
        else:
            result = apply_decisions(dataset, json.loads(args.decisions.read_text()))
    except (ReviewError, AnnotationError, json.JSONDecodeError) as error:
        print(json.dumps({'status': 'FAIL', 'error': str(error)}, indent=2))
        return 1
    text = json.dumps(result, indent=2, sort_keys=True) + '\n'
    if getattr(args, 'out', None):
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(text)
    print(json.dumps({'status': 'PASS', 'out': str(getattr(args, 'out', '')),
                      'occurrences': result.get('queueCount', len(result.get('occurrences', [])))},
                     indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
