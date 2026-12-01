import copy
import json
import unittest

from option_c_contract import (
    COMPATIBILITY_RULE, ContractError, alignment_conflicts, alignment_id,
    append_alignment_execution, append_lifecycle_event, assertion_id,
    compatibility_key, derived_fact_validity, validate_alignment,
    validate_assertion, validate_derived_fact,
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


def alignment(ontology='v1', status='ACCEPTED', property_key='uses', run='run-1',
              execution_status='COMPLETED', interpretation=None):
    record = {
        'assertionId': 'assertion-placeholder',
        'ontologyRelease': {'ontologyId': 'syn', 'releaseId': ontology,
                            'releaseDigest': 'sha256:' + ('3' if ontology == 'v1' else '4') * 64},
        'stpRelease': {'stpId': 'lexical', 'version': '1', 'digest': 'sha256:' + '5' * 64},
        'alignmentRelease': {'version': '1', 'digest': 'sha256:' + '6' * 64},
        'alignmentPolicyVersion': '1',
        'compatibilityRule': COMPATIBILITY_RULE,
        'interpretation': interpretation or {
            'subjectClass': 'Node', 'property': property_key,
            'direction': 'forward', 'objectClass': 'RPC'},
        'status': status,
        'executions': [{'producer': 'alignment-runner', 'runId': run,
                        'status': execution_status,
                        'configurationDigest': 'sha256:' + '7' * 64}],
        'evidence': ['m1', 'm2'],
    }
    record['alignmentId'] = alignment_id(record)
    return record


def accept(record):
    reviewed = append_lifecycle_event(record, 'REVIEWED', 'r1', 'evidence checked')
    return append_lifecycle_event(reviewed, 'ACCEPTED', 'r1', 'accepted')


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
        accepted = accept(first)
        self.assertEqual(before, json.dumps(accepted['evidence'], sort_keys=True))
        with self.assertRaises(ContractError):
            append_lifecycle_event(accepted, 'CANDIDATE', 'r1', 'bad transition')


class AlignmentTest(unittest.TestCase):
    def setUp(self):
        self.a = assertion()
        validate_assertion(self.a)

    def _align(self, ontology='v1', property_key='uses', run='run-1',
               status='ACCEPTED', execution_status='COMPLETED', interpretation=None):
        record = alignment(ontology, status=status, property_key=property_key, run=run,
                           execution_status=execution_status, interpretation=interpretation)
        record['assertionId'] = self.a['assertionId']
        record['alignmentId'] = alignment_id(record)
        return record

    def test_source_assertion_maps_differently_under_two_ontology_releases(self):
        first = self._align('v1')
        second = self._align('v2', interpretation={
            'subjectClass': 'Entity', 'property': 'uses',
            'direction': 'forward', 'objectClass': 'RemoteProcedureCall'})
        validate_alignment(first)
        validate_alignment(second)
        self.assertEqual(first['assertionId'], second['assertionId'])
        self.assertNotEqual(first['alignmentId'], second['alignmentId'])
        self.assertEqual(first['evidence'], second['evidence'])

    def test_rerun_preserves_identity_and_execution_history(self):
        first = self._align(run='run-1')
        second = self._align(run='run-2')
        self.assertEqual(first['alignmentId'], second['alignmentId'])
        merged = append_alignment_execution(first, second['executions'][0])
        self.assertEqual(merged['alignmentId'], first['alignmentId'])
        self.assertEqual([e['runId'] for e in merged['executions']], ['run-1', 'run-2'])
        self.assertEqual([e['status'] for e in merged['executions']], ['COMPLETED', 'COMPLETED'])

    def test_failed_and_partial_executions_are_recorded(self):
        base = self._align(run='run-1')
        failed = append_alignment_execution(base, {'producer': 'alignment-runner',
                                                   'runId': 'run-2', 'status': 'FAILED'})
        partial = append_alignment_execution(failed, {'producer': 'alignment-runner',
                                                      'runId': 'run-3', 'status': 'PARTIAL'})
        validate_alignment(partial)
        self.assertEqual([e['status'] for e in partial['executions']],
                         ['COMPLETED', 'FAILED', 'PARTIAL'])

    def test_identical_reruns_keep_both_histories(self):
        first = self._align(run='run-1')
        second = self._align(run='run-2')
        self.assertEqual(compatibility_key(first), compatibility_key(second))
        merged = append_alignment_execution(first, second['executions'][0])
        self.assertEqual(len(merged['executions']), 2)
        self.assertNotEqual(merged['executions'][0]['runId'], merged['executions'][1]['runId'])

    def test_compatible_alternatives_are_not_conflicts(self):
        first = self._align('v1')
        second = self._align('v1', run='run-2')
        second['confidence'] = 0.7
        second['rationale'] = 'same property, independent review'
        self.assertEqual(compatibility_key(first), compatibility_key(second))
        self.assertEqual(alignment_conflicts([first, second]), [])

    def test_compatibility_covers_direction_class_and_constraints(self):
        base = self._align('v1')

        def variant(**changes):
            record = copy.deepcopy(base)
            record['interpretation'].update(changes)
            record['alignmentId'] = alignment_id(record)
            return record

        for changes in ({'direction': 'reverse'}, {'subjectClass': 'Entity'},
                        {'objectClass': 'Procedure'}, {'constraints': {'scope': 'cluster'}}):
            self.assertEqual(len(alignment_conflicts([base, variant(**changes)])), 1, changes)

    def test_incompatible_same_release_conflict_is_detected(self):
        first = self._align('v1', 'uses')
        second = self._align('v1', 'depends_on')
        self.assertEqual(alignment_conflicts([first, second]),
                         [(self.a['assertionId'], first['ontologyRelease']['releaseDigest'])])

    def test_cross_release_interpretations_are_not_conflicts(self):
        self.assertEqual(alignment_conflicts([self._align('v1'), self._align('v2')]), [])


class DerivedFactTest(unittest.TestCase):
    def _fact_fixture(self):
        premise = accept(assertion())
        align = alignment('v1')
        align['assertionId'] = premise['assertionId']
        align['alignmentId'] = alignment_id(align)
        fact = {
            'factId': 'syn:fact:1', 'alignmentId': align['alignmentId'],
            'ruleId': 'rule-1', 'premises': [premise['assertionId']],
            'evidence': ['m1', 'm2'], 'ontologyRelease': align['ontologyRelease'],
            'alignmentRelease': align['alignmentRelease'],
        }
        return premise, align, fact

    def test_accepted_premises_and_alignment_materialise(self):
        premise, align, fact = self._fact_fixture()
        validate_derived_fact(fact, {premise['assertionId']: premise},
                              {align['alignmentId']: align})
        self.assertEqual(derived_fact_validity(fact, {premise['assertionId']: premise},
                                               {align['alignmentId']: align})['status'], 'VALID')

    def test_superseded_premise_makes_fact_stale(self):
        premise, align, fact = self._fact_fixture()
        superseded = append_lifecycle_event(premise, 'SUPERSEDED', 'r', 'source corrected')
        validity = derived_fact_validity(fact, {superseded['assertionId']: superseded},
                                         {align['alignmentId']: align})
        self.assertEqual(validity['status'], 'STALE')
        with self.assertRaises(ContractError):
            validate_derived_fact(fact, {superseded['assertionId']: superseded},
                                  {align['alignmentId']: align})

    def test_disputed_alignment_makes_fact_stale(self):
        premise, align, fact = self._fact_fixture()
        disputed = copy.deepcopy(align)
        disputed['status'] = 'DISPUTED'
        validity = derived_fact_validity(fact, {premise['assertionId']: premise},
                                         {disputed['alignmentId']: disputed})
        self.assertEqual(validity['status'], 'STALE')

    def test_rejected_premise_cannot_materialise(self):
        premise, align, fact = self._fact_fixture()
        rejected = append_lifecycle_event(assertion(), 'REJECTED', 'r', 'bad')
        with self.assertRaises(ContractError):
            validate_derived_fact(fact, {rejected['assertionId']: rejected},
                                  {align['alignmentId']: align})


if __name__ == '__main__':
    unittest.main()
