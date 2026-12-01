import copy
import json
import unittest

from option_c_contract import (
    ContractError, alignment_conflicts, alignment_id, append_lifecycle_event,
    assertion_id, validate_alignment, validate_assertion, validate_derived_fact,
)

CANONICAL = 'The node uses Remote Procedure Call (RPC).'
SOURCE = {
    'documentId': 'doc', 'sourceVersion': 'v1', 'sourceFormat': 'markdown',
    'chunkId': 'chunk-1',
    'canonicalProjection': {
        'projectionId': 'p1', 'contractId': 'c1', 'contractVersion': '1',
        'digest': 'sha256:' + '1' * 64,
    },
}
EVIDENCE = {
    'quote': CANONICAL, 'assertionSpan': [4, 42], 'subjectSpan': [4, 8],
    'relationSpan': [9, 13], 'objectSpan': [14, 37],
}


def assertion():
    record = {
        'source': copy.deepcopy(SOURCE),
        'evidence': copy.deepcopy(EVIDENCE),
        'assertion': {
            'subject': {'surface': 'node', 'mentionId': 'm1'},
            'relationPhrase': 'uses',
            'object': {'kind': 'entity', 'surface': 'Remote Procedure Call (RPC)', 'mentionId': 'm2'},
            'value': None, 'qualifiers': {}, 'modality': 'ASSERTED',
            'polarity': 'POSITIVE', 'attribution': None, 'uncertainty': None,
        },
        'producer': {'kind': 'MODEL', 'id': 'model-a', 'generation': 'g1',
                     'configurationDigest': 'sha256:' + '2' * 64},
        'lifecycle': {'status': 'CANDIDATE', 'supersedes': None, 'events': []},
    }
    record['assertionId'] = assertion_id(record)
    return record


def alignment(ontology='v1', status='ACCEPTED', property_key='uses', run='run-1'):
    record = {
        'assertionId': 'assertion-placeholder',
        'ontologyRelease': {'ontologyId': 'syn', 'releaseId': ontology,
                            'releaseDigest': 'sha256:' + ('3' if ontology == 'v1' else '4') * 64},
        'stpRelease': {'stpId': 'lexical', 'version': '1', 'digest': 'sha256:' + '5' * 64},
        'alignmentRelease': {'version': '1', 'digest': 'sha256:' + '6' * 64},
        'alignmentPolicyVersion': '1',
        'interpretation': {'subjectClass': 'Node', 'property': property_key,
                           'direction': 'forward', 'objectClass': 'RPC'},
        'status': status,
        'executionProvenance': {'producer': 'alignment-runner', 'runId': run,
                                'configurationDigest': 'sha256:' + '7' * 64},
        'evidence': ['m1', 'm2'],
    }
    record['alignmentId'] = alignment_id(record)
    return record


class AssertionIdentityTest(unittest.TestCase):
    def test_producer_and_prompt_changes_do_not_change_identity(self):
        first = assertion()
        second = assertion()
        second['producer'] = {'kind': 'MODEL', 'id': 'model-b', 'generation': 'g2',
                              'configurationDigest': 'sha256:' + '8' * 64}
        self.assertEqual(first['assertionId'], second['assertionId'])

    def test_source_version_change_changes_identity(self):
        first = assertion()
        second = assertion()
        second['source']['sourceVersion'] = 'v2'
        second['assertionId'] = assertion_id(second)
        self.assertNotEqual(first['assertionId'], second['assertionId'])

    def test_evidence_is_unchanged_by_lifecycle(self):
        first = assertion()
        before = json.dumps(first['evidence'], sort_keys=True)
        accepted = append_lifecycle_event(first, 'REVIEWED', 'r1', 'evidence checked')
        accepted = append_lifecycle_event(accepted, 'ACCEPTED', 'r1', 'accepted')
        self.assertEqual(before, json.dumps(accepted['evidence'], sort_keys=True))
        with self.assertRaises(ContractError):
            append_lifecycle_event(accepted, 'CANDIDATE', 'r1', 'bad transition')


class AlignmentTest(unittest.TestCase):
    def setUp(self):
        self.a = assertion()
        validate_assertion(self.a)

    def _align(self, ontology='v1', property_key='uses', run='run-1'):
        record = alignment(ontology, property_key=property_key, run=run)
        record['assertionId'] = self.a['assertionId']
        record['alignmentId'] = alignment_id(record)
        return record

    def test_realignment_across_ontology_versions_preserves_assertion(self):
        first = self._align('v1')
        second = self._align('v2')
        validate_alignment(first)
        validate_alignment(second)
        self.assertEqual(first['assertionId'], second['assertionId'])
        self.assertNotEqual(first['alignmentId'], second['alignmentId'])

    def test_rerun_does_not_overwrite_alignment_identity(self):
        first = self._align(run='run-1')
        second = self._align(run='run-2')
        self.assertEqual(first['alignmentId'], second['alignmentId'])
        self.assertNotEqual(first['executionProvenance']['runId'],
                            second['executionProvenance']['runId'])

    def test_same_release_conflict_is_detected(self):
        first = self._align('v1', 'uses')
        second = self._align('v1', 'depends_on')
        self.assertEqual(alignment_conflicts([first, second]), [(self.a['assertionId'], first['ontologyRelease']['releaseDigest'])])

    def test_cross_release_interpretations_are_not_conflicts(self):
        self.assertEqual(alignment_conflicts([self._align('v1'), self._align('v2')]), [])


class DerivedFactTest(unittest.TestCase):
    def test_only_accepted_premises_and_alignment_can_materialise(self):
        first = assertion()
        accepted = append_lifecycle_event(first, 'REVIEWED', 'r', 'ok')
        accepted = append_lifecycle_event(accepted, 'ACCEPTED', 'r', 'ok')
        align = alignment('v1')
        align['assertionId'] = accepted['assertionId']
        align['alignmentId'] = alignment_id(align)
        fact = {
            'factId': 'syn:fact:1', 'alignmentId': align['alignmentId'],
            'ruleId': 'rule-1', 'premises': [accepted['assertionId']],
            'evidence': ['m1', 'm2'], 'ontologyRelease': align['ontologyRelease'],
            'alignmentRelease': align['alignmentRelease'],
        }
        validate_derived_fact(fact, {accepted['assertionId']: accepted},
                              {align['alignmentId']: align})
        rejected = append_lifecycle_event(first, 'REJECTED', 'r', 'bad')
        with self.assertRaises(ContractError):
            validate_derived_fact(fact, {rejected['assertionId']: rejected},
                                  {align['alignmentId']: align})


if __name__ == '__main__':
    unittest.main()
