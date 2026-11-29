#!/usr/bin/env python3
"""Build revision 3 candidates from the adjudicated revision 2 baseline.

Candidates are UNREVIEWED. Revision 2 remains immutable; revision 3 records its
previousDatasetDigest. Overlapping legacy occurrences are flagged for explicit
human policy resolution.
"""
from __future__ import annotations

import argparse
import copy
import hashlib
import json
import sys
from pathlib import Path

from occurrence_identity import occurrence_id
from validate_gold_v2 import dataset_digest, validate_dataset

EXPANSIONS = [
    {'surface': 'Preface', 'semanticType': 'Section', 'producerTrack': 'STRUCTURAL',
     'marker': '\nPreface\n', 'offset': 1,
     'note': 'Uncovered heading from the frozen source; structural expansion candidate.'},
    {'surface': '1', 'semanticType': 'Edition', 'producerTrack': 'METADATA',
     'marker': '**Edition:** ', 'offset': len('**Edition:** '),
     'note': 'Missing metadata value; occurrence-level metadata candidate.'},
    {'surface': 'synthetic-distributed-systems-primer-v1', 'semanticType': 'Document ID',
     'producerTrack': 'METADATA', 'marker': '**Document ID:** ', 'offset': len('**Document ID:** '),
     'note': 'Missing metadata value; occurrence-level metadata candidate.'},
    {'surface': 'CC0-1.0', 'semanticType': 'SPDX-License-Identifier', 'producerTrack': 'METADATA',
     'marker': 'SPDX-License-Identifier: ', 'offset': len('SPDX-License-Identifier: '),
     'note': 'Missing metadata value; occurrence-level metadata candidate.'},
    {'surface': 'synthetic fixture; generated for ingestion testing', 'semanticType': 'Source',
     'producerTrack': 'METADATA', 'marker': 'Source: ', 'offset': len('Source: '),
     'note': 'Missing metadata value; occurrence-level metadata candidate.'},
    {'surface': 'fixture metadata; not domain knowledge', 'semanticType': 'Version',
     'producerTrack': 'METADATA', 'marker': 'Version: ', 'offset': len('Version: '),
     'note': 'Missing metadata value; occurrence-level metadata candidate.'},
    {'surface': 'Remote Procedure Call (RPC)', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '**Remote Procedure Call (RPC)**', 'offset': 2,
     'note': 'Combined expression candidate; policy says this is one occurrence. It overlaps the legacy RPC occurrence at 1222-1225, which requires explicit policy resolution.'},
    {'surface': 'Fault tolerance', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '**Fault tolerance**', 'offset': 2,
     'note': 'Capitalized bold definition occurrence; policy preserves exact surface and span.'},
    {'surface': 'Node', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '| Node |', 'offset': 2,
     'note': 'Glossary/table occurrence; eligible under the occurrence-level policy.'},
    {'surface': 'Message', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '| Message |', 'offset': 2,
     'note': 'Glossary/table occurrence; eligible under the occurrence-level policy.'},
    {'surface': 'Replicated log', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '| Replicated log |', 'offset': 2,
     'note': 'Glossary/table occurrence; eligible under the occurrence-level policy.'},
    {'surface': 'Fault tolerance', 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
     'marker': '| Fault tolerance |', 'offset': 2,
     'note': 'Glossary/table occurrence; eligible under the occurrence-level policy.'},
]

POLICY = {
    'mode': 'OCCURRENCE_LEVEL',
    'capitalizationPreserved': True,
    'tableMentionsInScope': True,
    'glossaryMentionsInScope': True,
    'combinedExpressionIsOneOccurrence': True,
    'aliasEquivalenceSeparateFromOccurrenceIdentity': True,
    'overlappingPositiveOccurrencesForbidden': True,
}
CONFIG_DIGEST = 'sha256:' + hashlib.sha256(
    json.dumps({'expansions': EXPANSIONS, 'policy': POLICY}, sort_keys=True,
               separators=(',', ':')).encode('utf-8')).hexdigest()


def _span(text: str, item: dict) -> tuple[int, int]:
    index = text.find(item['marker'])
    if index < 0:
        raise ValueError(f"marker not found: {item['marker']!r}")
    start = index + item['offset']
    end = start + len(item['surface'])
    if text[start:end] != item['surface']:
        raise ValueError(f"surface mismatch at {start}: {text[start:end]!r}")
    return start, end


def _overlaps(a, b) -> bool:
    return not (a[1] <= b[0] or a[0] >= b[1])


def build(base: dict, canonical: str) -> dict:
    validate_dataset(base)
    canonical_digest = 'sha256:' + hashlib.sha256(canonical.encode('utf-8')).hexdigest()
    projection = base['source']['canonicalProjection']
    if canonical_digest != projection['digest']:
        raise ValueError(f'canonical digest mismatch: {canonical_digest} != {projection["digest"]}')

    result = copy.deepcopy(base)
    new_occurrences = []
    for item in EXPANSIONS:
        start, end = _span(canonical, item)
        new_occurrences.append({
            'occurrenceId': occurrence_id(
                base['source']['documentId'], base['source']['sourceFormat'],
                base['source']['sourceDigest'], base['source']['sourceVersion'],
                projection['digest'], item['producerTrack'], start, end, item['surface']),
            'sourceDocumentId': base['source']['documentId'],
            'sourceFormat': base['source']['sourceFormat'],
            'canonicalIdentity': copy.deepcopy(projection),
            'span': {'start': start, 'end': end, 'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
            'surface': item['surface'],
            'semanticType': item['semanticType'],
            'producerTrack': item['producerTrack'],
            'annotationStatus': 'UNREVIEWED',
            'reviewStatus': 'PROPOSED',
            'evidence': {'kind': 'EXACT', 'canonicalSlice': item['surface']},
            'provenance': {
                'annotator': 'RULE',
                'configurationDigest': CONFIG_DIGEST,
                'ontologyReleaseId': base['ontology']['releaseId'],
                'ontologyReleaseDigest': base['ontology']['releaseDigest'],
                'recordedAt': '2026-11-29T00:00:00Z',
            },
            'notes': item['note'],
        })

    base_ids = {o['occurrenceId'] for o in base['occurrences']}
    for occurrence in new_occurrences:
        if occurrence['occurrenceId'] in base_ids:
            raise ValueError(f"duplicate occurrence: {occurrence['occurrenceId']}")

    conflicts = []
    for new in new_occurrences:
        if new['producerTrack'] != 'LEXICAL':
            continue
        new_span = (new['span']['start'], new['span']['end'])
        for old in base['occurrences']:
            if old['producerTrack'] != 'LEXICAL' or old['span'] == new['span']:
                continue
            old_span = (old['span']['start'], old['span']['end'])
            if _overlaps(new_span, old_span):
                conflicts.append({
                    'occurrenceId': old['occurrenceId'],
                    'surface': old['surface'],
                    'span': [old_span[0], old_span[1]],
                    'newCandidateSurface': new['surface'],
                    'newCandidateSpan': [new_span[0], new_span[1]],
                    'requiredAction': 'Explicit human adjudication must resolve the overlap; do not retain overlapping positive occurrences.',
                })

    result['datasetStatus'] = 'CANDIDATE'
    result['datasetRevision'] = base['datasetRevision'] + 1
    result['previousDatasetDigest'] = base['datasetDigest']
    result['annotationPolicy']['guidelinesVersion'] = 'gold-v2-occurrence-policy-v1'
    result['annotationPolicy']['scope']['sourceScope'] = (
        'full frozen Markdown source as P1 structural canonical text; occurrence-level '
        'annotation policy; revision 3 expansion candidates; not exhaustive')
    result['annotationPolicy']['occurrencePolicy'] = POLICY
    result['occurrences'] = base['occurrences'] + new_occurrences
    result['policyReview'] = {
        'overlapConflicts': conflicts,
        'note': 'Revision 2 is immutable. Conflicts must be resolved by explicit human decisions in revision 3.',
    }
    result['datasetDigest'] = dataset_digest(result)
    validate_dataset(result)
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description='Build Gold v2 revision 3 candidate inventory')
    parser.add_argument('--base', type=Path, required=True)
    parser.add_argument('--canonical', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args(argv)
    base = json.loads(args.base.read_text())
    result = build(base, args.canonical.read_text())
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps({
        'out': str(args.out),
        'revision': result['datasetRevision'],
        'previousDatasetDigest': result['previousDatasetDigest'],
        'datasetId': result['datasetId'],
        'occurrences': len(result['occurrences']),
        'newCandidates': len(EXPANSIONS),
        'overlapConflicts': len(result['policyReview']['overlapConflicts']),
        'datasetDigest': result['datasetDigest'],
    }, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
