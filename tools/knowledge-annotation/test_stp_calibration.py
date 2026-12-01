import copy
import json
import shutil
import tempfile
import unittest
from pathlib import Path

from stp_calibration import (
    DEFAULT_ROOT, REPO_ROOT, evaluate, load_inputs, sha256_file,
    validate_fixture, write_results,
)


class StpCalibrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.fixture, cls.rules, cls.manifest = load_inputs(DEFAULT_ROOT)
        cls.results = evaluate(cls.fixture, cls.rules)

    def _resolve(self, relative):
        candidate = DEFAULT_ROOT / relative
        return candidate if candidate.exists() else REPO_ROOT / relative

    def test_manifest_checksums_match(self):
        for relative, digest in self.manifest['inputChecksums'].items():
            self.assertEqual(sha256_file(self._resolve(relative)), digest)

    def test_rule_catalog_separates_hard_and_soft(self):
        rules = {r['ruleId']: r for r in self.rules['rules']}
        self.assertEqual({r['class'] for r in rules.values()}, {'HARD', 'SOFT'})
        self.assertFalse(rules['STP-ARG-CARDINALITY-ONE']['active'])
        self.assertEqual(rules['STP-ARG-CARDINALITY-ONE']['status'], 'RETIRED')
        self.assertTrue(rules['STP-HARD-COORDINATION-PRESERVE']['active'])
        self.assertTrue(rules['STP-SOFT-SINGULAR-PREFERENCE']['active'])
        self.assertGreater(rules['STP-HARD-COORDINATION-PRESERVE']['precedence'],
                           rules['STP-SOFT-SINGULAR-PREFERENCE']['precedence'])
        self.assertIn('STP-SOFT-SINGULAR-PREFERENCE',
                      rules['STP-HARD-COORDINATION-PRESERVE']['overrides'])
        self.assertTrue(rules['STP-SOFT-SINGULAR-PREFERENCE']['cannotOverrideHard'])
        self.assertGreater(rules['STP-HARD-CONTRADICTION-DISPUTE']['precedence'],
                           rules['STP-HARD-COORDINATION-PRESERVE']['precedence'])

    def test_regression_is_traced_to_exact_candidate_and_rule(self):
        diagnosis = self.results['diagnosis']
        self.assertEqual(diagnosis['candidateId'], 'cand-5')
        self.assertEqual(diagnosis['overConstrainingRule'], 'STP-ARG-CARDINALITY-ONE')
        self.assertEqual(diagnosis['ruleStatus'], 'RETIRED')
        self.assertEqual(diagnosis['calibratedRule'], 'STP-HARD-COORDINATION-PRESERVE')
        self.assertEqual(diagnosis['baselineArgumentOutcome'], 'wrong')
        self.assertEqual(diagnosis['calibratedArgumentOutcome'], 'correct')
        self.assertTrue(diagnosis['regressionResolved'])
        self.assertFalse(diagnosis['reintroducedCardinalityRule'])
        self.assertEqual(diagnosis['contradictionCandidate'], 'cand-7')
        self.assertEqual(diagnosis['calibratedContradictionStatus'], 'CONTRADICTION')

    def test_calibration_preserves_gains_without_regression(self):
        rows = self.results['dimensionComparison']
        for dimension in ('modality', 'attribution', 'temporal', 'qualifiers'):
            self.assertEqual(rows[dimension]['status'], 'IMPROVED', dimension)
        self.assertEqual(rows['arguments']['status'], 'UNCHANGED')
        self.assertEqual(self.results['decision']['regressions'], [])
        self.assertEqual(self.results['decision']['calibratedStatus'],
                         'CALIBRATED_NO_REGRESSION_FIXTURE_ONLY')

    def test_unresolved_interpretations_are_preserved(self):
        self.assertEqual(self.results['arms']['C-baseline']['unresolvedPreserved'], 0)
        self.assertEqual(self.results['arms']['C-calibrated']['unresolvedPreserved'], 1)
        self.assertEqual(self.results['diagnosis']['calibratedUnresolvedStatus'], 'UNRESOLVED')
        self.assertEqual(self.results['arms']['C-baseline']['contradictionPreserved'], 0)
        self.assertEqual(self.results['arms']['C-calibrated']['contradictionPreserved'], 1)

    def test_safeguards_and_boundaries(self):
        safeguards = self.results['safeguards']
        self.assertEqual(safeguards['unsupportedIncrease'], 0)
        self.assertEqual(safeguards['fidelityLoss'], 0.0)
        self.assertFalse(safeguards['ontologyDependentBiasB'])
        self.assertFalse(safeguards['ontologyDependentBiasC'])
        self.assertTrue(self.results['decision']['stpAdvantageStillUnproven'])
        self.assertFalse(self.results['decision']['modelEvaluationAuthorized'])
        self.assertFalse(self.results['decision']['productionChangeAuthorized'])

    def test_negative_control_soft_precedence_over_hard_fails(self):
        rules = copy.deepcopy(self.rules)
        for rule in rules['rules']:
            if rule['ruleId'] == 'STP-SOFT-SINGULAR-PREFERENCE':
                rule['precedence'] = 1000
        with self.assertRaises(ValueError):
            validate_fixture(self.fixture, rules)

    def test_negative_control_coordination_outside_scope_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for candidate in fixture['candidateInventory']:
            if candidate['candidateId'] == 'cand-5':
                candidate['coordination']['explicit'] = False
        with self.assertRaises(ValueError):
            validate_fixture(fixture, self.rules)

    def test_negative_control_coordination_on_contradiction_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-7':
                output['ruleAttribution']['object'] = 'STP-HARD-COORDINATION-PRESERVE'
        with self.assertRaises(ValueError):
            validate_fixture(fixture, self.rules)

    def test_negative_control_reintroduced_cardinality_rule_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-5':
                output['ruleAttribution']['object'] = 'STP-ARG-CARDINALITY-ONE'
        with self.assertRaises(ValueError):
            validate_fixture(fixture, self.rules)

    def test_negative_control_contradiction_forced_to_single_reading_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-7':
                output['interpretationStatus'] = 'RESOLVED_SINGLE'
        with self.assertRaises(ValueError):
            validate_fixture(fixture, self.rules)

    def test_negative_control_active_hard_cardinality_rule_fails(self):
        rules = copy.deepcopy(self.rules)
        for rule in rules['rules']:
            if rule['ruleId'] == 'STP-ARG-CARDINALITY-ONE':
                rule['active'] = True
        with self.assertRaises(ValueError):
            validate_fixture(self.fixture, rules)

    def test_negative_control_calibration_forces_single_object_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-5':
                output['assertion']['object'] = 'Raft'
        with self.assertRaises(ValueError):
            evaluate(fixture, self.rules)

    def test_negative_control_missing_rule_attribution_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-1':
                output['ruleAttribution'].pop('modality')
        with self.assertRaises(ValueError):
            evaluate(fixture, self.rules)

    def test_negative_control_unresolved_forced_fails(self):
        fixture = copy.deepcopy(self.fixture)
        for output in fixture['arms']['C-calibrated']['outputs']:
            if output['candidateId'] == 'cand-6':
                output['interpretationStatus'] = 'RESOLVED_SINGLE'
        with self.assertRaises(ValueError):
            validate_fixture(fixture, self.rules)

    def test_determinism_and_replay(self):
        self.assertEqual(evaluate(self.fixture, self.rules),
                         evaluate(*load_inputs(DEFAULT_ROOT)[:2]))
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            shutil.copy(DEFAULT_ROOT / 'manifest.json', root / 'manifest.json')
            shutil.copy(DEFAULT_ROOT / 'fixture.json', root / 'fixture.json')
            shutil.copy(DEFAULT_ROOT / 'stp-rules.json', root / 'stp-rules.json')
            fixture, rules, _ = load_inputs(root)
            self.assertEqual(evaluate(fixture, rules), self.results)

    def test_committed_results_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            fresh = write_results(DEFAULT_ROOT, Path(tmp))
            self.assertEqual(fresh, self.results)
            expected = DEFAULT_ROOT / 'expected'
            for name in ('results.json', 'results.md', 'SHA256SUMS'):
                self.assertEqual((Path(tmp) / name).read_text(),
                                 (expected / name).read_text(), name)


if __name__ == '__main__':
    unittest.main()
