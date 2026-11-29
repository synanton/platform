import copy
import unittest

from occurrence_identity import occurrence_id
from review import ReviewError, apply_decisions, build_queue
from validate_gold_v2 import dataset_digest, validate_dataset

TEXT = 'RPC Node'
DIGEST = 'sha256:' + '1' * 64
CANONICAL_ID = 'ct-v1:' + DIGEST


def occurrence(surface, start, end):
    return {
        'occurrenceId': occurrence_id('doc', 'markdown', DIGEST, 'v1', DIGEST,
                                      'LEXICAL', start, end, surface),
        'sourceDocumentId': 'doc',
        'sourceFormat': 'markdown',
        'canonicalIdentity': {
            'projectionId': 'p1', 'contractId': 'c1', 'contractVersion': '1',
            'digest': DIGEST, 'canonicalTextId': CANONICAL_ID,
        },
        'span': {'start': start, 'end': end, 'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
        'surface': surface,
        'semanticType': 'Concept',
        'producerTrack': 'LEXICAL',
        'annotationStatus': 'UNREVIEWED',
        'reviewStatus': 'PROPOSED',
        'evidence': {'kind': 'EXACT', 'canonicalSlice': surface},
        'provenance': {'annotator': 'RULE', 'recordedAt': '2026-11-29T00:00:00Z'},
    }


def dataset():
    doc = {
        'schemaVersion': 'knowledge-annotation-v1',
        'datasetId': 'review-test',
        'datasetVersion': '0.1.0',
        'datasetRevision': 1,
        'datasetStatus': 'CANDIDATE',
        'ontology': {'ontologyId': 'it-books', 'releaseId': 'r1', 'releaseDigest': '2' * 64},
        'source': {
            'documentId': 'doc', 'sourceFormat': 'markdown', 'mediaType': 'text/markdown',
            'sourceDigest': DIGEST, 'sourceVersion': 'v1',
            'canonicalProjection': {
                'projectionId': 'p1', 'contractId': 'c1', 'contractVersion': '1',
                'digest': DIGEST, 'canonicalTextId': CANONICAL_ID,
            },
        },
        'annotationPolicy': {
            'spanUnit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN',
            'normalization': 'NFC', 'lineEndings': 'LF',
            'scope': {'sourceScope': 'test', 'includedTracks': ['LEXICAL']},
        },
        'occurrences': [occurrence('RPC', 0, 3), occurrence('Node', 4, 8)],
    }
    doc['datasetDigest'] = dataset_digest(doc)
    return doc


SESSION = {
    'sessionId': 'session-1', 'reviewer': 'reviewer-1',
    'reviewedAt': '2026-11-29T01:00:00Z', 'policyVersion': 'v1',
}


class ReviewTest(unittest.TestCase):
    def test_queue_contains_unreviewed_occurrences(self):
        queue = build_queue(dataset())
        self.assertEqual(queue['queueCount'], 2)
        self.assertEqual({q['surface'] for q in queue['queue']}, {'RPC', 'Node'})

    def test_apply_creates_adjudicated_revision_with_lineage(self):
        original = dataset()
        result = apply_decisions(original, {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': original['occurrences'][0]['occurrenceId'],
                 'annotationStatus': 'POSITIVE', 'notes': 'clear'},
                {'occurrenceId': original['occurrences'][1]['occurrenceId'],
                 'annotationStatus': 'NEGATIVE'},
            ],
        })
        self.assertEqual(result['datasetStatus'], 'ADJUDICATED')
        self.assertEqual(result['datasetRevision'], 2)
        self.assertEqual(result['previousDatasetDigest'], original['datasetDigest'])
        self.assertTrue(all(o['reviewStatus'] == 'HUMAN_ADJUDICATED' for o in result['occurrences']))
        self.assertTrue(all(o['provenance']['reviewer'] == 'reviewer-1' for o in result['occurrences']))
        self.assertEqual(validate_dataset(result)['statusCounts'], {'NEGATIVE': 1, 'POSITIVE': 1})
        self.assertEqual(build_queue(result)['queueCount'], 0)

    def test_missing_decisions_fail(self):
        original = dataset()
        with self.assertRaisesRegex(ReviewError, 'unreviewed occurrences'):
            apply_decisions(original, {
                'reviewSession': SESSION,
                'decisions': [{'occurrenceId': original['occurrences'][0]['occurrenceId'],
                               'annotationStatus': 'POSITIVE'}],
            })

    def test_disagreement_requires_explicit_resolution_and_is_preserved(self):
        original = dataset()
        occurrence_id = original['occurrences'][0]['occurrenceId']
        decisions = {
            'reviewSession': SESSION,
            'decisions': [
                {'decisionId': 'a', 'occurrenceId': occurrence_id, 'annotationStatus': 'POSITIVE'},
                {'decisionId': 'b', 'occurrenceId': occurrence_id, 'annotationStatus': 'AMBIGUOUS'},
                {'occurrenceId': original['occurrences'][1]['occurrenceId'],
                 'annotationStatus': 'NEGATIVE'},
            ],
        }
        with self.assertRaisesRegex(ReviewError, 'unresolved disagreements'):
            apply_decisions(original, decisions)
        decisions['resolutions'] = {occurrence_id: 'b'}
        result = apply_decisions(original, decisions)
        log = result['reviewSession']['decisionLog']
        self.assertEqual(len(log), 3)
        self.assertEqual([entry['selected'] for entry in log if entry['occurrenceId'] == occurrence_id],
                         [False, True])
        self.assertEqual(result['occurrences'][0]['annotationStatus'], 'AMBIGUOUS')

    def test_invalid_status_fails(self):
        original = dataset()
        with self.assertRaisesRegex(ReviewError, 'invalid annotationStatus'):
            apply_decisions(original, {
                'reviewSession': SESSION,
                'decisions': [
                    {'occurrenceId': original['occurrences'][0]['occurrenceId'],
                     'annotationStatus': 'UNREVIEWED'},
                ],
            })


if __name__ == '__main__':
    unittest.main()


class ReviewRevisionTest(unittest.TestCase):
    def _decisions(self, doc, statuses):
        return {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': occurrence['occurrenceId'], 'annotationStatus': status}
                for occurrence, status in zip(doc['occurrences'], statuses)
            ],
        }

    def test_same_decisions_are_deterministic(self):
        original = dataset()
        decisions = self._decisions(original, ['POSITIVE', 'NEGATIVE'])
        first = apply_decisions(original, decisions)
        second = apply_decisions(original, decisions)
        self.assertEqual(first, second)
        self.assertEqual(first['datasetDigest'], second['datasetDigest'])
        self.assertEqual(original, dataset())

    def test_revised_decision_creates_new_revision_without_mutating_prior(self):
        original = dataset()
        first = apply_decisions(original, self._decisions(original, ['POSITIVE', 'NEGATIVE']))
        first_snapshot = copy.deepcopy(first)
        second = apply_decisions(first, self._decisions(first, ['POSITIVE', 'POSITIVE']))
        self.assertEqual(first, first_snapshot)
        self.assertEqual(second['datasetRevision'], first['datasetRevision'] + 1)
        self.assertEqual(second['previousDatasetDigest'], first['datasetDigest'])
        self.assertNotEqual(second['datasetDigest'], first['datasetDigest'])
        self.assertEqual(second['occurrences'][1]['annotationStatus'], 'POSITIVE')
        self.assertEqual(first['occurrences'][1]['annotationStatus'], 'NEGATIVE')
        self.assertEqual(validate_dataset(second)['statusCounts'], {'POSITIVE': 2})


class ReviewProposalFieldTest(unittest.TestCase):
    def _decisions(self, doc, statuses):
        return {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': occurrence['occurrenceId'], 'annotationStatus': status}
                for occurrence, status in zip(doc['occurrences'], statuses)
            ],
        }

    def test_rationale_and_source_context_are_preserved_in_decision_log(self):
        original = dataset()
        decisions = self._decisions(original, ['POSITIVE', 'NEGATIVE'])
        decisions['decisions'][0]['rationale'] = 'clear domain term'
        decisions['decisions'][0]['sourceContext'] = '[RPC] Node'
        result = apply_decisions(original, decisions)
        entry = result['reviewSession']['decisionLog'][0]
        self.assertEqual(entry['rationale'], 'clear domain term')
        self.assertEqual(entry['sourceContext'], '[RPC] Node')

    def test_ai_proposed_document_is_rejected(self):
        original = dataset()
        decisions = self._decisions(original, ['POSITIVE', 'NEGATIVE'])
        decisions['documentType'] = 'AI_PROPOSED_REVIEW_NOT_HUMAN_DECISIONS'
        with self.assertRaisesRegex(ReviewError, 'human adjudication'):
            apply_decisions(original, decisions)

    def test_template_and_placeholders_are_rejected(self):
        original = dataset()
        decisions = self._decisions(original, ['POSITIVE', 'NEGATIVE'])
        decisions['documentType'] = 'HUMAN_REVIEW_REQUIRED_NOT_ADJUDICATED'
        with self.assertRaisesRegex(ReviewError, 'human adjudication'):
            apply_decisions(original, decisions)
        decisions.pop('documentType')
        decisions['reviewSession'] = {**SESSION, 'reviewer': 'REPLACE_WITH_HUMAN_REVIEWER'}
        with self.assertRaisesRegex(ReviewError, 'replace reviewer'):
            apply_decisions(original, decisions)


class ReviewCarryForwardTest(unittest.TestCase):
    def _mixed(self):
        doc = dataset()
        first = doc['occurrences'][0]
        first['annotationStatus'] = 'POSITIVE'
        first['reviewStatus'] = 'HUMAN_ADJUDICATED'
        first['provenance']['reviewer'] = 'prior-reviewer'
        first['provenance']['reviewedAt'] = '2026-11-28T00:00:00Z'
        doc['datasetDigest'] = dataset_digest(doc)
        return doc

    def _decisions(self, doc, only_second=True):
        items = doc['occurrences'][1:] if only_second else doc['occurrences']
        return {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': occurrence['occurrenceId'], 'annotationStatus': 'NEGATIVE'}
                for occurrence in items
            ],
        }

    def test_existing_human_adjudication_is_carried_forward(self):
        mixed = self._mixed()
        result = apply_decisions(mixed, self._decisions(mixed))
        self.assertEqual(result['datasetStatus'], 'ADJUDICATED')
        self.assertEqual(result['datasetRevision'], mixed['datasetRevision'] + 1)
        self.assertEqual(result['reviewSession']['carriedForwardCount'], 1)
        self.assertEqual(result['reviewSession']['carriedForwardOccurrenceIds'],
                         [mixed['occurrences'][0]['occurrenceId']])
        self.assertEqual(len(result['reviewSession']['decisionLog']), 1)
        self.assertEqual(result['occurrences'][0]['provenance']['reviewer'], 'prior-reviewer')
        self.assertEqual(result['occurrences'][1]['annotationStatus'], 'NEGATIVE')
        self.assertEqual(result['occurrences'][1]['provenance']['reviewer'], 'reviewer-1')

    def test_missing_decision_for_unreviewed_occurrence_fails(self):
        mixed = self._mixed()
        decisions = {'reviewSession': SESSION, 'decisions': [
            {'occurrenceId': mixed['occurrences'][0]['occurrenceId'],
             'annotationStatus': 'POSITIVE'}]}
        with self.assertRaisesRegex(ReviewError, 'unreviewed occurrences'):
            apply_decisions(mixed, decisions)

    def test_existing_occurrence_can_be_explicitly_overridden(self):
        mixed = self._mixed()
        decisions = self._decisions(mixed, only_second=False)
        decisions['decisions'][0]['annotationStatus'] = 'AMBIGUOUS'
        result = apply_decisions(mixed, decisions)
        self.assertEqual(result['reviewSession']['carriedForwardCount'], 0)
        self.assertEqual(len(result['reviewSession']['decisionLog']), 2)
        self.assertEqual(result['occurrences'][0]['annotationStatus'], 'AMBIGUOUS')
        self.assertEqual(result['occurrences'][0]['provenance']['reviewer'], 'reviewer-1')


class ReviewTargetRevisionTest(unittest.TestCase):
    def test_candidate_draft_can_be_finalized_at_current_revision(self):
        mixed = ReviewCarryForwardTest()._mixed()
        mixed['datasetRevision'] = 3
        mixed['previousDatasetDigest'] = 'sha256:' + '9' * 64
        mixed['datasetDigest'] = dataset_digest(mixed)
        decisions = ReviewCarryForwardTest()._decisions(mixed)
        decisions['targetDatasetRevision'] = 3
        result = apply_decisions(mixed, decisions)
        self.assertEqual(result['datasetRevision'], 3)
        self.assertEqual(result['reviewSession']['targetDatasetRevision'], 3)
        self.assertEqual(result['previousDatasetDigest'], mixed['datasetDigest'])

    def test_target_revision_requires_candidate_lineage(self):
        original = dataset()
        decisions = ReviewCarryForwardTest()._decisions(original)
        decisions['targetDatasetRevision'] = 1
        with self.assertRaisesRegex(ReviewError, 'requires a CANDIDATE draft'):
            apply_decisions(original, decisions)


class ReviewOverlapPolicyTest(unittest.TestCase):
    def test_overlapping_positive_lexical_occurrences_are_rejected(self):
        doc = dataset()
        overlapping = occurrence('PC', 1, 3)
        doc['occurrences'].append(overlapping)
        doc['datasetDigest'] = dataset_digest(doc)
        decisions = {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': item['occurrenceId'], 'annotationStatus': 'POSITIVE'}
                for item in doc['occurrences']
            ],
        }
        with self.assertRaisesRegex(ReviewError, 'overlapping positive lexical'):
            apply_decisions(doc, decisions)

    def test_overlap_with_non_positive_occurrence_is_allowed(self):
        doc = dataset()
        overlapping = occurrence('PC', 1, 3)
        doc['occurrences'].append(overlapping)
        doc['datasetDigest'] = dataset_digest(doc)
        decisions = {
            'reviewSession': SESSION,
            'decisions': [
                {'occurrenceId': doc['occurrences'][0]['occurrenceId'],
                 'annotationStatus': 'POSITIVE'},
                {'occurrenceId': doc['occurrences'][1]['occurrenceId'],
                 'annotationStatus': 'NEGATIVE'},
                {'occurrenceId': overlapping['occurrenceId'],
                 'annotationStatus': 'OUT_OF_SCOPE'},
            ],
        }
        result = apply_decisions(doc, decisions)
        self.assertEqual(result['datasetStatus'], 'ADJUDICATED')
