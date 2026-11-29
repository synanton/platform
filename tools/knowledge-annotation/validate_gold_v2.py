#!/usr/bin/env python3
"""Validate a format-neutral knowledge annotation dataset (Gold v2 schema v1)."""
from __future__ import annotations

import argparse
import collections
import hashlib
import json
import re
from pathlib import Path

from occurrence_identity import is_valid_occurrence_id, occurrence_id as compute_occurrence_id

TRACKS = {'STRUCTURAL', 'METADATA', 'LEXICAL', 'RELATION', 'ONTOLOGY'}
STATUSES = {'POSITIVE', 'NEGATIVE', 'AMBIGUOUS', 'OUT_OF_SCOPE', 'UNREVIEWED'}
REVIEW_STATUSES = {'PROPOSED', 'HUMAN_ADJUDICATED', 'REJECTED'}
ANNOTATORS = {'HUMAN', 'MODEL', 'RULE', 'ADJUDICATION'}
DIGEST = re.compile(r'^sha256:[0-9a-f]{64}$')
ONTOLOGY_DIGEST = re.compile(r'^[0-9a-f]{64}$')
CANONICAL_ID = re.compile(r'^ct-v1:sha256:[0-9a-f]{64}$')


class AnnotationError(ValueError):
    pass


def _require(node, fields, where):
    for field in fields:
        if field not in node:
            raise AnnotationError(f'{where}: missing {field}')


def validate_dataset(doc):
    if not isinstance(doc, dict):
        raise AnnotationError('root: dataset must be an object')
    _require(doc, ['schemaVersion', 'datasetId', 'datasetVersion', 'datasetRevision',
                   'datasetDigest', 'datasetStatus', 'ontology', 'source',
                   'annotationPolicy', 'occurrences'], 'root')
    if doc['schemaVersion'] != 'knowledge-annotation-v1':
        raise AnnotationError('root: unsupported schemaVersion')
    for field in ['datasetId', 'datasetVersion']:
        if not isinstance(doc[field], str) or not doc[field].strip():
            raise AnnotationError(f'root: {field} must be non-blank')
    if doc['datasetStatus'] not in {'CANDIDATE', 'ADJUDICATED'}:
        raise AnnotationError('root: datasetStatus must be CANDIDATE or ADJUDICATED')
    if not isinstance(doc['datasetRevision'], int) or doc['datasetRevision'] < 1:
        raise AnnotationError('root: datasetRevision must be an integer >= 1')
    if not isinstance(doc['datasetDigest'], str) or not DIGEST.fullmatch(doc['datasetDigest']):
        raise AnnotationError('root: datasetDigest must be sha256:<64 lowercase hex>')
    if doc['datasetDigest'] != dataset_digest(doc):
        raise AnnotationError('root: datasetDigest does not match the canonical dataset content')
    if doc['datasetRevision'] > 1 and 'previousDatasetDigest' not in doc:
        raise AnnotationError('root: datasetRevision > 1 requires previousDatasetDigest')
    if 'previousDatasetDigest' in doc and (not isinstance(doc['previousDatasetDigest'], str)
                                           or not DIGEST.fullmatch(doc['previousDatasetDigest'])):
        raise AnnotationError('root: previousDatasetDigest must be sha256:<64 lowercase hex>')

    ontology = doc['ontology']
    if not isinstance(ontology, dict):
        raise AnnotationError('ontology: must be an object')
    _require(ontology, ['ontologyId', 'releaseId', 'releaseDigest'], 'ontology')
    for field in ['ontologyId', 'releaseId']:
        if not isinstance(ontology[field], str) or not ontology[field].strip():
            raise AnnotationError(f'ontology: {field} must be non-blank')
    if not isinstance(ontology['releaseDigest'], str) or not ONTOLOGY_DIGEST.fullmatch(ontology['releaseDigest']):
        raise AnnotationError('ontology: releaseDigest must be 64 lowercase hex')

    source = doc['source']
    if not isinstance(source, dict):
        raise AnnotationError('source: must be an object')
    _require(source, ['documentId', 'sourceFormat', 'mediaType', 'sourceDigest', 'sourceVersion'], 'source')
    for field in ['documentId', 'sourceFormat', 'mediaType', 'sourceDigest', 'sourceVersion']:
        if not isinstance(source[field], str) or not source[field].strip():
            raise AnnotationError(f'source: {field} must be non-blank')
    if 'canonicalProjection' in source:
        _validate_canonical(source['canonicalProjection'], 'source.canonicalProjection')

    policy = doc['annotationPolicy']
    if not isinstance(policy, dict):
        raise AnnotationError('annotationPolicy: must be an object')
    _require(policy, ['spanUnit', 'boundary', 'normalization', 'lineEndings', 'scope'], 'annotationPolicy')
    if policy['spanUnit'] != 'UTF16_CODE_UNIT':
        raise AnnotationError('annotationPolicy: spanUnit must be UTF16_CODE_UNIT')
    if policy['boundary'] != 'HALF_OPEN':
        raise AnnotationError('annotationPolicy: boundary must be HALF_OPEN')
    if policy['normalization'] != 'NFC':
        raise AnnotationError('annotationPolicy: normalization must be NFC')
    if policy['lineEndings'] != 'LF':
        raise AnnotationError('annotationPolicy: lineEndings must be LF')
    scope = policy['scope']
    if not isinstance(scope, dict):
        raise AnnotationError('annotationPolicy.scope: must be an object')
    _require(scope, ['sourceScope', 'includedTracks'], 'annotationPolicy.scope')
    if not isinstance(scope['sourceScope'], str) or not scope['sourceScope'].strip():
        raise AnnotationError('annotationPolicy.scope: sourceScope must be non-blank')
    if not isinstance(scope['includedTracks'], list) or not scope['includedTracks']:
        raise AnnotationError('annotationPolicy.scope: includedTracks must be a non-empty array')
    for track in scope['includedTracks']:
        if track not in TRACKS:
            raise AnnotationError('annotationPolicy.scope: invalid includedTracks entry')

    occurrences = doc['occurrences']
    if not isinstance(occurrences, list):
        raise AnnotationError('occurrences: must be an array')
    seen_ids = set()
    seen_keys = set()
    track_counts = collections.Counter()
    status_counts = collections.Counter()
    review_counts = collections.Counter()
    for index, occurrence in enumerate(occurrences):
        where = f'occurrences[{index}]'
        _validate_occurrence(occurrence, where, doc['datasetStatus'], source, ontology)
        occurrence_id = occurrence['occurrenceId']
        expected_id = compute_occurrence_id(
            occurrence['sourceDocumentId'], occurrence['sourceFormat'], source['sourceDigest'],
            source['sourceVersion'], occurrence['canonicalIdentity']['digest'],
            occurrence['producerTrack'], occurrence['span']['start'], occurrence['span']['end'],
            occurrence['surface'])
        if not is_valid_occurrence_id(occurrence_id) or occurrence_id != expected_id:
            raise AnnotationError(f'{where}: occurrenceId must equal {expected_id}')
        if occurrence_id in seen_ids:
            raise AnnotationError(f'{where}: duplicate occurrenceId {occurrence_id}')
        seen_ids.add(occurrence_id)
        span = occurrence['span']
        key = (occurrence['sourceDocumentId'], occurrence['sourceFormat'],
               occurrence['producerTrack'], span['start'], span['end'],
               occurrence['surface'])
        if key in seen_keys:
            raise AnnotationError(f'{where}: duplicate occurrence key {key}')
        seen_keys.add(key)
        track_counts[occurrence['producerTrack']] += 1
        status_counts[occurrence['annotationStatus']] += 1
        review_counts[occurrence['reviewStatus']] += 1

    return {
        'datasetId': doc['datasetId'],
        'datasetStatus': doc['datasetStatus'],
        'occurrenceCount': len(occurrences),
        'trackCounts': dict(sorted(track_counts.items())),
        'statusCounts': dict(sorted(status_counts.items())),
        'reviewCounts': dict(sorted(review_counts.items())),
    }


def dataset_digest(doc):
    payload = {key: value for key, value in doc.items() if key != 'datasetDigest'}
    canonical = json.dumps(payload, sort_keys=True, separators=(',', ':'), ensure_ascii=False)
    return 'sha256:' + hashlib.sha256(canonical.encode('utf-8')).hexdigest()


def _validate_canonical(identity, where):
    if not isinstance(identity, dict):
        raise AnnotationError(f'{where}: must be an object')
    _require(identity, ['projectionId', 'contractId', 'contractVersion', 'digest', 'canonicalTextId'], where)
    for field in ['projectionId', 'contractId', 'contractVersion']:
        if not isinstance(identity[field], str) or not identity[field].strip():
            raise AnnotationError(f'{where}: {field} must be non-blank')
    if not isinstance(identity['digest'], str) or not DIGEST.fullmatch(identity['digest']):
        raise AnnotationError(f'{where}: digest must be sha256:<64 lowercase hex>')
    if not isinstance(identity['canonicalTextId'], str) or not CANONICAL_ID.fullmatch(identity['canonicalTextId']):
        raise AnnotationError(f'{where}: canonicalTextId must be ct-v1:sha256:<64 lowercase hex>')
    if identity['canonicalTextId'] != 'ct-v1:' + identity['digest']:
        raise AnnotationError(f'{where}: canonicalTextId must equal ct-v1:<digest>')


def _validate_occurrence(occurrence, where, dataset_status, source, ontology):
    if not isinstance(occurrence, dict):
        raise AnnotationError(f'{where}: must be an object')
    _require(occurrence, ['occurrenceId', 'sourceDocumentId', 'sourceFormat', 'canonicalIdentity',
                          'span', 'surface', 'semanticType', 'producerTrack',
                          'annotationStatus', 'reviewStatus', 'evidence', 'provenance'], where)
    for field in ['occurrenceId', 'sourceDocumentId', 'sourceFormat', 'surface', 'semanticType']:
        if not isinstance(occurrence[field], str) or not occurrence[field].strip():
            raise AnnotationError(f'{where}: {field} must be non-blank')
    if occurrence['sourceDocumentId'] != source['documentId']:
        raise AnnotationError(f'{where}: sourceDocumentId must match source.documentId')
    if occurrence['sourceFormat'] != source['sourceFormat']:
        raise AnnotationError(f'{where}: sourceFormat must match source.sourceFormat')
    _validate_canonical(occurrence['canonicalIdentity'], f'{where}.canonicalIdentity')
    if 'canonicalProjection' in source:
        expected = source['canonicalProjection']
        actual = occurrence['canonicalIdentity']
        for field in ['projectionId', 'contractId', 'contractVersion', 'digest', 'canonicalTextId']:
            if actual[field] != expected[field]:
                raise AnnotationError(f'{where}: canonicalIdentity.{field} must match source.canonicalProjection')

    span = occurrence['span']
    if not isinstance(span, dict):
        raise AnnotationError(f'{where}.span: must be an object')
    _require(span, ['start', 'end', 'unit', 'boundary'], f'{where}.span')
    if span['unit'] != 'UTF16_CODE_UNIT' or span['boundary'] != 'HALF_OPEN':
        raise AnnotationError(f'{where}.span: unit/boundary must be UTF16_CODE_UNIT/HALF_OPEN')
    if not isinstance(span['start'], int) or not isinstance(span['end'], int):
        raise AnnotationError(f'{where}.span: start/end must be integers')
    if span['start'] < 0 or span['end'] <= span['start']:
        raise AnnotationError(f'{where}.span: invalid half-open range')

    if occurrence['producerTrack'] not in TRACKS:
        raise AnnotationError(f'{where}: invalid producerTrack')
    if occurrence['annotationStatus'] not in STATUSES:
        raise AnnotationError(f'{where}: invalid annotationStatus')
    if occurrence['reviewStatus'] not in REVIEW_STATUSES:
        raise AnnotationError(f'{where}: invalid reviewStatus')
    if dataset_status == 'ADJUDICATED':
        if occurrence['annotationStatus'] == 'UNREVIEWED':
            raise AnnotationError(f'{where}: adjudicated dataset cannot contain UNREVIEWED occurrences')
        if occurrence['reviewStatus'] != 'HUMAN_ADJUDICATED':
            raise AnnotationError(f'{where}: adjudicated occurrence must be HUMAN_ADJUDICATED')

    evidence = occurrence['evidence']
    if not isinstance(evidence, dict):
        raise AnnotationError(f'{where}.evidence: must be an object')
    _require(evidence, ['kind', 'canonicalSlice'], f'{where}.evidence')
    if evidence['kind'] not in {'EXACT', 'PARTIAL', 'UNAVAILABLE'}:
        raise AnnotationError(f'{where}.evidence: invalid kind')
    if not isinstance(evidence['canonicalSlice'], str):
        raise AnnotationError(f'{where}.evidence: canonicalSlice must be a string')
    if evidence['kind'] != 'UNAVAILABLE' and evidence['canonicalSlice'] != occurrence['surface']:
        raise AnnotationError(f'{where}.evidence: canonicalSlice must equal surface')

    provenance = occurrence['provenance']
    if not isinstance(provenance, dict):
        raise AnnotationError(f'{where}.provenance: must be an object')
    _require(provenance, ['annotator', 'recordedAt'], f'{where}.provenance')
    if provenance['annotator'] not in ANNOTATORS:
        raise AnnotationError(f'{where}.provenance: invalid annotator')
    if not isinstance(provenance['recordedAt'], str) or not provenance['recordedAt'].strip():
        raise AnnotationError(f'{where}.provenance: recordedAt must be non-blank')
    if provenance['annotator'] == 'MODEL':
        for field in ['modelId', 'promptVersion', 'schemaDigest', 'configurationDigest',
                      'ontologyReleaseId', 'ontologyReleaseDigest']:
            if not isinstance(provenance.get(field), str) or not provenance[field].strip():
                raise AnnotationError(f'{where}.provenance: MODEL requires {field}')
    if dataset_status == 'ADJUDICATED':
        if not isinstance(provenance.get('reviewer'), str) or not provenance['reviewer'].strip():
            raise AnnotationError(f'{where}.provenance: adjudicated occurrence requires reviewer')
        if not isinstance(provenance.get('reviewedAt'), str) or not provenance['reviewedAt'].strip():
            raise AnnotationError(f'{where}.provenance: adjudicated occurrence requires reviewedAt')


def main(argv=None):
    parser = argparse.ArgumentParser(description='Validate a Gold v2 annotation dataset')
    parser.add_argument('dataset', type=Path)
    parser.add_argument('--out', type=Path)
    args = parser.parse_args(argv)
    try:
        doc = json.loads(args.dataset.read_text())
        summary = validate_dataset(doc)
        result = {'status': 'PASS', **summary}
        code = 0
    except (AnnotationError, json.JSONDecodeError) as error:
        result = {'status': 'FAIL', 'error': str(error)}
        code = 1
    text = json.dumps(result, indent=2) + '\n'
    if args.out:
        args.out.write_text(text)
    print(text, end='')
    return code


if __name__ == '__main__':
    raise SystemExit(main())
