#!/usr/bin/env python3
"""Generate the offline-demo adjudicated Gold v2 fixture and provider-neutral candidates."""
from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
sys.path.insert(0, str(ROOT / 'knowledge-annotation'))
from occurrence_identity import occurrence_id  # noqa: E402
from validate_gold_v2 import dataset_digest  # noqa: E402

TEXT = '# RPC\nAuthor: Ada\nRPC alpha\nNode beta\nRaft gamma\nFault tolerance delta\nMessage passing epsilon'
VERSION = 'offline-demo-v1'
DIGEST = 'sha256:' + hashlib.sha256(TEXT.encode('utf-8')).hexdigest()
CANONICAL_ID = 'ct-v1:' + DIGEST
ONTOLOGY = {
    'ontologyId': 'it-books',
    'releaseId': '47fe38f8-9f72-481b-826a-6c5b12a6027a',
    'releaseDigest': '3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c',
}


def span(surface):
    start = TEXT.index(surface)
    return start, start + len(surface)


def occurrence(surface, semantic_type, track, status):
    start, end = span(surface)
    return {
        'occurrenceId': occurrence_id('offline-demo-doc', 'markdown',
                                      DIGEST, VERSION, DIGEST, track,
                                      start, end, surface),
        'sourceDocumentId': 'offline-demo-doc',
        'sourceFormat': 'markdown',
        'canonicalIdentity': {
            'projectionId': 'offline-demo-canonical-text',
            'contractId': 'synanton.offline-demo-text',
            'contractVersion': '1',
            'digest': DIGEST,
            'canonicalTextId': CANONICAL_ID,
        },
        'span': {'start': start, 'end': end, 'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
        'surface': surface,
        'semanticType': semantic_type,
        'producerTrack': track,
        'annotationStatus': status,
        'reviewStatus': 'HUMAN_ADJUDICATED',
        'evidence': {'kind': 'EXACT', 'canonicalSlice': surface},
        'provenance': {
            'annotator': 'HUMAN',
            'recordedAt': '2026-11-29T00:00:00Z',
            'reviewer': 'offline-fixture-reviewer',
            'reviewedAt': '2026-11-29T00:00:00Z',
        },
    }


def build_gold():
    dataset = {
        'schemaVersion': 'knowledge-annotation-v1',
        'datasetId': 'offline-demo-gold-v2',
        'datasetVersion': '1.0.0',
        'datasetRevision': 1,
        'datasetStatus': 'ADJUDICATED',
        'ontology': ONTOLOGY,
        'source': {
            'documentId': 'offline-demo-doc',
            'sourceFormat': 'markdown',
            'mediaType': 'text/markdown',
            'sourceDigest': DIGEST,
            'sourceVersion': VERSION,
            'sourcePath': 'tools/it-books-synthetic/model_benchmark/fixtures/offline-demo/canonical-text.txt',
            'canonicalProjection': {
                'projectionId': 'offline-demo-canonical-text',
                'contractId': 'synanton.offline-demo-text',
                'contractVersion': '1',
                'digest': DIGEST,
                'canonicalTextId': CANONICAL_ID,
            },
        },
        'annotationPolicy': {
            'spanUnit': 'UTF16_CODE_UNIT',
            'boundary': 'HALF_OPEN',
            'normalization': 'NFC',
            'lineEndings': 'LF',
            'guidelinesVersion': 'offline-demo-v1',
            'scope': {
                'sourceScope': 'offline demonstration fixture only; not the corpus',
                'includedTracks': ['STRUCTURAL', 'METADATA', 'LEXICAL'],
                'includedRegions': ['full demo text'],
                'excludedRegions': [],
            },
        },
        'occurrences': [
            occurrence('# RPC', 'Section', 'STRUCTURAL', 'POSITIVE'),
            occurrence('Author', 'Author', 'METADATA', 'POSITIVE'),
            occurrence('RPC', 'Concept', 'LEXICAL', 'POSITIVE'),
            occurrence('Node', 'Concept', 'LEXICAL', 'POSITIVE'),
            occurrence('Raft', 'Concept', 'LEXICAL', 'NEGATIVE'),
            occurrence('Fault tolerance', 'Concept', 'LEXICAL', 'AMBIGUOUS'),
            occurrence('Message passing', 'Concept', 'LEXICAL', 'OUT_OF_SCOPE'),
        ],
    }
    dataset['datasetDigest'] = dataset_digest(dataset)
    return dataset


def candidate(cid, surface, proposed_type, start, end, source_version=VERSION):
    return {
        'candidateId': cid,
        'surface': surface,
        'proposedType': proposed_type,
        'span': [start, end],
        'evidence': {
            'sourceVersionId': source_version,
            'extractionGeneration': 'offline-demo-gen-1',
            'projectionDigest': DIGEST,
        },
    }


def build_candidates():
    def s(surface):
        return span(surface)
    items = [
        candidate('cand:rpc-exact', 'RPC', 'Concept', *s('RPC')),
        candidate('cand:rpc-wrong-type', 'RPC', 'Algorithm', *s('RPC')),
        candidate('cand:node-exact', 'Node', 'Concept', *s('Node')),
        candidate('cand:node-duplicate', 'Node', 'Concept', *s('Node')),
        candidate('cand:raft-negative', 'Raft', 'Concept', *s('Raft')),
        candidate('cand:fault-ambiguous', 'Fault tolerance', 'Concept', *s('Fault tolerance')),
        candidate('cand:message-out-of-scope', 'Message passing', 'Concept', *s('Message passing')),
        candidate('cand:invalid-range', 'Out of range', 'Concept', 200, 210),
        candidate('cand:missing-provenance', 'Node', 'Concept', *s('Node'), source_version=''),
    ]
    return items


def main():
    (HERE / 'offline-demo' / 'canonical-text.txt').write_text(TEXT)
    (HERE / 'offline-demo' / 'gold-v2-adjudicated.json').write_text(
        json.dumps(build_gold(), indent=2) + '\n')
    (HERE / 'offline-demo' / 'raw-candidates.json').write_text(
        json.dumps(build_candidates(), indent=2) + '\n')
    print('wrote offline demo fixture')


if __name__ == '__main__':
    main()
