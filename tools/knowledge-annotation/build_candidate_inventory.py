#!/usr/bin/env python3
"""Build a Gold v2 CANDIDATE occurrence inventory from a canonical text and seed gold surfaces.

Model/rule output is PROPOSED/UNREVIEWED. It is never accepted gold.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from occurrence_identity import occurrence_id
from validate_gold_v2 import dataset_digest

TRACK_BY_TYPE = {
    'Book': 'STRUCTURAL',
    'Chapter': 'STRUCTURAL',
    'Section': 'STRUCTURAL',
    'Author': 'METADATA',
    'Concept': 'LEXICAL',
    'Algorithm': 'LEXICAL',
}


def build_inventory(canonical_text: str, gold: dict, source_format: str,
                    projection_id: str, contract_id: str, contract_version: str,
                    scope: str) -> dict:
    canonical_bytes = canonical_text.encode('utf-8')
    canonical_digest = 'sha256:' + hashlib.sha256(canonical_bytes).hexdigest()
    fixture = gold['fixture']
    ontology = gold['ontology']
    occurrences = []
    index = 0
    for mention in gold['mentions']:
        surface = mention['surface']
        semantic_type = mention['type']
        track = TRACK_BY_TYPE.get(semantic_type)
        if track is None:
            continue
        cursor = canonical_text.find(surface)
        while cursor != -1:
            start, end = cursor, cursor + len(surface)
            occurrences.append({
                'occurrenceId': occurrence_id(
                    fixture['documentId'], source_format, fixture['sourceSha256'],
                    fixture['fixtureVersion'], canonical_digest, track,
                    start, end, surface),
                'sourceDocumentId': fixture['documentId'],
                'sourceFormat': source_format,
                'canonicalIdentity': {
                    'projectionId': projection_id,
                    'contractId': contract_id,
                    'contractVersion': contract_version,
                    'digest': canonical_digest,
                    'canonicalTextId': 'ct-v1:' + canonical_digest,
                },
                'span': {'start': start, 'end': end,
                         'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
                'surface': surface,
                'semanticType': semantic_type,
                'producerTrack': track,
                'annotationStatus': 'UNREVIEWED',
                'reviewStatus': 'PROPOSED',
                'evidence': {'kind': 'EXACT', 'canonicalSlice': surface},
                'provenance': {
                    'annotator': 'RULE',
                    'configurationDigest': canonical_digest,
                    'ontologyReleaseId': ontology['releaseId'],
                    'ontologyReleaseDigest': ontology['releaseDigest'],
                    'recordedAt': '2026-11-29T00:00:00Z',
                },
                'notes': f'seed occurrence from Gold v1 surface {mention["id"]}; requires adjudication',
            })
            index += 1
            cursor = canonical_text.find(surface, cursor + 1)
    dataset = {
        'schemaVersion': 'knowledge-annotation-v1',
        'datasetId': 'it-books-gold-v2-candidate',
        'datasetVersion': '0.1.0',
        'datasetRevision': 1,
        'datasetStatus': 'CANDIDATE',
        'ontology': {
            'ontologyId': ontology['ontologyId'],
            'releaseId': ontology['releaseId'],
            'releaseDigest': ontology['releaseDigest'],
        },
        'source': {
            'documentId': fixture['documentId'],
            'sourceFormat': source_format,
            'mediaType': fixture['mediaType'],
            'sourceDigest': fixture['sourceSha256'],
            'sourceVersion': fixture['fixtureVersion'],
            'sourcePath': fixture['sourcePath'],
            'canonicalProjection': {
                'projectionId': projection_id,
                'contractId': contract_id,
                'contractVersion': contract_version,
                'digest': canonical_digest,
                'canonicalTextId': 'ct-v1:' + canonical_digest,
            },
        },
        'annotationPolicy': {
            'spanUnit': 'UTF16_CODE_UNIT',
            'boundary': 'HALF_OPEN',
            'normalization': 'NFC',
            'lineEndings': 'LF',
            'guidelinesVersion': 'gold-v2-candidate-v1',
            'scope': {
                'sourceScope': scope,
                'includedTracks': ['STRUCTURAL', 'METADATA', 'LEXICAL'],
                'includedRegions': ['full canonical text'],
                'excludedRegions': [],
            },
        },
        'occurrences': occurrences,
    }
    dataset['datasetDigest'] = dataset_digest(dataset)
    return dataset


def main(argv=None):
    parser = argparse.ArgumentParser(description='Build a Gold v2 candidate occurrence inventory')
    parser.add_argument('--canonical-text', type=Path, required=True)
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--source-format', default='markdown')
    parser.add_argument('--projection-id', default='p1-structural-text')
    parser.add_argument('--contract-id', default='synanton.p1-structural-text')
    parser.add_argument('--contract-version', default='1')
    parser.add_argument('--scope', default='full frozen Markdown source as P1 structural canonical text; '
                                      'seed occurrences limited to Gold v1 surfaces')
    args = parser.parse_args(argv)
    canonical = args.canonical_text.read_text()
    gold = json.loads(args.gold.read_text())
    dataset = build_inventory(canonical, gold, args.source_format,
                              args.projection_id, args.contract_id,
                              args.contract_version, args.scope)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(dataset, indent=2) + '\n')
    print(json.dumps({'out': str(args.out), 'occurrences': len(dataset['occurrences']),
                      'datasetDigest': dataset['datasetDigest']}, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
