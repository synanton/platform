import copy
import json
import shutil
import tempfile
import unittest
from pathlib import Path

from stp_comparison import (
    DEFAULT_ROOT, REPO_ROOT, evaluate, load_fixture, sha256_file,
    validate_fixture, write_results,
)


class StpComparisonTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.fixture = load_fixture(DEFAULT_ROOT)
        cls.results = evaluate(cls.fixture)

    def _resolve(self, relative):
        candidate = DEFAULT_ROOT / relative
        return candidate if candidate.exists() else REPO_ROOT / relative

    def test_manifest_checksums_match(self):
        manifest = json.loads((DEFAULT_ROOT / 'manifest.json').read_text())
        for relative, digest in manifest['inputChecksums'].items():
            self.assertEqual(sha256_file(self._resolve(relative)), digest)

    def test_candidate_parity(self):
        validate_fixture(self.fixture)
        inventory = {c['candidateId'] for c in self.fixture['candidateInventory']}
        for arm in self.fixture['arms'].values():
            self.assertEqual({o['candidateId'] for o in arm['outputs']}, inventory)

    def test_dimension_outcomes(self):
        rows = self.results['dimensionComparison']
        self.assertEqual((rows['relation']['B'], rows['relation']['C']), (5, 5))
        self.assertEqual((rows['arguments']['B'], rows['arguments']['C']), (5, 4))
        self.assertEqual((rows['modality']['B'], rows['modality']['C']), (3, 5))
        self.assertEqual((rows['attribution']['B'], rows['attribution']['C']), (4, 5))
        self.assertEqual((rows['temporal']['B'], rows['temporal']['C']), (2, 5))
        self.assertEqual((rows['qualifiers']['B'], rows['qualifiers']['C']), (3, 4))

    def test_mixed_decision_is_not_an_stp_win(self):
        decision = self.results['decision']
        self.assertEqual(decision['status'], 'PARTIAL_WITH_REGRESSION')
        self.assertFalse(decision['stpAdvantage'])
        self.assertIn('modality', decision['improvements'])
        self.assertEqual(decision['regressions'], ['arguments'])
        self.assertFalse(decision['modelEvaluationAuthorized'])

    def test_safeguards(self):
        safeguards = self.results['safeguards']
        self.assertEqual(safeguards['unsupportedIncrease'], 0)
        self.assertEqual(safeguards['fidelityLoss'], 0.0)
        self.assertFalse(safeguards['ontologyDependentBiasB'])
        self.assertFalse(safeguards['ontologyDependentBiasC'])
        self.assertEqual(self.results['arms']['B']['validUnannotatedRetained'], 1)
        self.assertEqual(self.results['arms']['C']['validUnannotatedRetained'], 1)

    def test_negative_control_silent_omission_fails(self):
        fixture = copy.deepcopy(self.fixture)
        fixture['arms']['C']['outputs'] = [
            o for o in fixture['arms']['C']['outputs'] if o['candidateId'] != 'cand-5']
        with self.assertRaises(ValueError):
            validate_fixture(fixture)

    def test_negative_control_unsupported_assertion_is_visible(self):
        fixture = copy.deepcopy(self.fixture)
        fixture['arms']['C']['outputs'].append({
            'candidateId': 'cand-valid', 'assertion': {'relation': 'unsupported'},
            'evidenceValid': True, 'provenanceComplete': True, 'ontologyIds': []})
        fixture['arms']['C']['outputs'] = [o for o in fixture['arms']['C']['outputs']
                                           if o['candidateId'] != 'cand-valid' or o is fixture['arms']['C']['outputs'][-1]]
        result = evaluate(fixture)
        self.assertGreater(result['arms']['C']['unsupportedAssertions'], 0)

    def test_results_are_deterministic(self):
        self.assertEqual(evaluate(load_fixture(DEFAULT_ROOT)), evaluate(load_fixture(DEFAULT_ROOT)))

    def test_clean_replay(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            shutil.copy(DEFAULT_ROOT / 'manifest.json', root / 'manifest.json')
            shutil.copy(DEFAULT_ROOT / 'fixture.json', root / 'fixture.json')
            self.assertEqual(evaluate(load_fixture(root)), self.results)

    def test_committed_results_match_fresh_evaluation(self):
        with tempfile.TemporaryDirectory() as tmp:
            fresh = write_results(DEFAULT_ROOT, Path(tmp))
            self.assertEqual(fresh, self.results)
            expected = DEFAULT_ROOT / 'expected'
            for name in ('results.json', 'results.md', 'SHA256SUMS'):
                self.assertEqual((Path(tmp) / name).read_text(),
                                 (expected / name).read_text(), name)


if __name__ == '__main__':
    unittest.main()
