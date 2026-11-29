import copy, sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from occurrence_identity import occurrence_id as compute_occurrence_id
from validate_gold_v2 import AnnotationError, dataset_digest, validate_dataset

DIGEST = 'sha256:' + 'a' * 64
ONTOLOGY_DIGEST = 'b' * 64
BASE = {
    'schemaVersion': 'knowledge-annotation-v1',
    'datasetId': 'it-books-v2-candidate',
    'datasetVersion': '0.1.0',
    'datasetRevision': 1,
    'datasetStatus': 'CANDIDATE',
    'ontology': {
        'ontologyId': 'it-books',
        'releaseId': '47fe38f8-9f72-481b-826a-6c5b12a6027a',
        'releaseDigest': ONTOLOGY_DIGEST,
    },
    'source': {
        'documentId': 'synthetic-distributed-systems-primer-v1',
        'sourceFormat': 'markdown',
        'mediaType': 'text/markdown',
        'sourceDigest': 'c' * 64,
        'sourceVersion': '6937e6eb-0f26-570d-aed0-76b37c91cde1',
        'canonicalProjection': {
            'projectionId': 'canonical-text',
            'contractId': 'synanton.canonical-text',
            'contractVersion': '1',
            'digest': DIGEST,
            'canonicalTextId': 'ct-v1:' + DIGEST,
        },
    },
    'annotationPolicy': {
        'spanUnit': 'UTF16_CODE_UNIT',
        'boundary': 'HALF_OPEN',
        'normalization': 'NFC',
        'lineEndings': 'LF',
        'guidelinesVersion': '1',
        'scope': {
            'sourceScope': 'full frozen Markdown source',
            'includedTracks': ['STRUCTURAL', 'METADATA', 'LEXICAL'],
            'includedRegions': ['body', 'appendices'],
            'excludedRegions': [],
        },
    },
    'occurrences': [{
        'occurrenceId': 'gold2:occ:' + '0' * 64,
        'sourceDocumentId': 'synthetic-distributed-systems-primer-v1',
        'sourceFormat': 'markdown',
        'canonicalIdentity': {
            'projectionId': 'canonical-text',
            'contractId': 'synanton.canonical-text',
            'contractVersion': '1',
            'digest': DIGEST,
            'canonicalTextId': 'ct-v1:' + DIGEST,
        },
        'span': {'start': 1222, 'end': 1225, 'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
        'surface': 'RPC',
        'semanticType': 'Concept',
        'producerTrack': 'LEXICAL',
        'annotationStatus': 'POSITIVE',
        'reviewStatus': 'PROPOSED',
        'evidence': {'kind': 'EXACT', 'canonicalSlice': 'RPC'},
        'provenance': {
            'annotator': 'MODEL',
            'modelId': 'model-a',
            'promptVersion': 'prompt-v1',
            'schemaDigest': 'd' * 64,
            'configurationDigest': 'e' * 64,
            'ontologyReleaseId': '47fe38f8-9f72-481b-826a-6c5b12a6027a',
            'ontologyReleaseDigest': ONTOLOGY_DIGEST,
            'recordedAt': '2026-11-28T00:00:00Z',
        },
    }],
}


def finalize(doc):
    for occ in doc['occurrences']:
        occ['occurrenceId'] = compute_occurrence_id(
            occ['sourceDocumentId'], occ['sourceFormat'], doc['source']['sourceDigest'],
            doc['source']['sourceVersion'], occ['canonicalIdentity']['digest'],
            occ['producerTrack'], occ['span']['start'], occ['span']['end'], occ['surface'])
    doc['datasetDigest'] = dataset_digest(doc)
    return doc


class GoldV2ValidationTest(unittest.TestCase):
    def setUp(self):
        self.doc = finalize(copy.deepcopy(BASE))

    def test_valid_candidate(self):
        result = validate_dataset(self.doc)
        self.assertEqual(result['occurrenceCount'], 1)
        self.assertEqual(result['trackCounts']['LEXICAL'], 1)

    def test_valid_adjudicated(self):
        doc = copy.deepcopy(self.doc)
        doc['datasetStatus'] = 'ADJUDICATED'
        occ = doc['occurrences'][0]
        occ['reviewStatus'] = 'HUMAN_ADJUDICATED'
        occ['provenance']['annotator'] = 'HUMAN'
        occ['provenance']['reviewer'] = 'reviewer-1'
        occ['provenance']['reviewedAt'] = '2026-11-28T01:00:00Z'
        finalize(doc)
        result = validate_dataset(doc)
        self.assertEqual(result['occurrenceCount'], 1)

    def test_rejects_invalid_track(self):
        self.doc['occurrences'][0]['producerTrack'] = 'DOMAIN'
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_rejects_invalid_span(self):
        self.doc['occurrences'][0]['span']['end'] = 1222
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_rejects_surface_slice_mismatch(self):
        self.doc['occurrences'][0]['evidence']['canonicalSlice'] = 'RP'
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_rejects_duplicate_occurrence_id(self):
        self.doc['occurrences'].append(copy.deepcopy(self.doc['occurrences'][0]))
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_adjudicated_rejects_unreviewed(self):
        doc = copy.deepcopy(self.doc)
        doc['datasetStatus'] = 'ADJUDICATED'
        occ = doc['occurrences'][0]
        occ['annotationStatus'] = 'UNREVIEWED'
        occ['reviewStatus'] = 'HUMAN_ADJUDICATED'
        occ['provenance']['reviewer'] = 'reviewer-1'
        occ['provenance']['reviewedAt'] = '2026-11-28T01:00:00Z'
        finalize(doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(doc)

    def test_rejects_canonical_id_mismatch(self):
        self.doc['occurrences'][0]['canonicalIdentity']['canonicalTextId'] = 'ct-v1:sha256:' + 'f' * 64
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_model_requires_prompt_and_schema(self):
        del self.doc['occurrences'][0]['provenance']['promptVersion']
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_source_document_mismatch(self):
        self.doc['occurrences'][0]['sourceDocumentId'] = 'other-doc'
        finalize(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_rejects_stale_dataset_digest(self):
        self.doc['datasetDigest'] = 'sha256:' + '0' * 64
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)

    def test_rejects_unstable_occurrence_id(self):
        self.doc['occurrences'][0]['occurrenceId'] = 'gold2:occ:' + '0' * 64
        self.doc['datasetDigest'] = dataset_digest(self.doc)
        with self.assertRaises(AnnotationError):
            validate_dataset(self.doc)


if __name__ == '__main__':
    unittest.main()
