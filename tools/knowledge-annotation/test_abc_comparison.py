import json
import tempfile
import unittest
from pathlib import Path

from abc_comparison import (
    DEFAULT_ROOT, evaluate, load_fixture, sha256_file, validate_fixture,
    write_results,
)


class AbcComparisonTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.fixture = load_fixture(DEFAULT_ROOT)
        cls.results = evaluate(cls.fixture)

    def test_manifest_checksums_match(self):
        manifest = json.loads((DEFAULT_ROOT / 'manifest.json').read_text())
        for relative, digest in manifest['inputChecksums'].items():
            self.assertEqual(sha256_file(Path(relative)), digest)

    def test_fixture_parity_and_required_cases(self):
        validate_fixture(self.fixture)
        self.assertEqual(self.fixture['documents'][0]['documentId'], 'doc-alpha')
        self.assertEqual(set(self.fixture['ontologyReleases']), {'v1', 'v2'})

    def test_results_are_deterministic(self):
        first = evaluate(load_fixture(DEFAULT_ROOT))
        second = evaluate(load_fixture(DEFAULT_ROOT))
        self.assertEqual(first, second)
        self.assertEqual(first['determinism']['checksum'], second['determinism']['checksum'])

    def test_metrics_are_separated(self):
        for arm in ('A', 'B', 'C'):
            metrics = self.results['arms'][arm]
            for section in ('semantic', 'validUnannotated', 'evidenceBinding',
                            'relationCompleteness', 'alignment', 'entityResolution',
                            'realignment', 'provenance', 'governance', 'executionHistory'):
                self.assertIn(section, metrics)

    def test_valid_unannotated_candidates_are_not_false_positives(self):
        self.assertEqual(self.results['arms']['B']['semantic']['falsePositives'], 1)
        self.assertEqual(self.results['arms']['B']['validUnannotated']['retained'], 1)
        self.assertEqual(self.results['arms']['C']['semantic']['falsePositives'], 0)
        self.assertEqual(self.results['arms']['C']['validUnannotated']['retained'], 1)

    def test_discriminating_governance_outcomes(self):
        a, b, c = (self.results['arms'][arm] for arm in ('A', 'B', 'C'))
        self.assertFalse(a['realignment']['reExtractionFree'])
        self.assertTrue(b['realignment']['reExtractionFree'])
        self.assertTrue(c['realignment']['reExtractionFree'])
        self.assertEqual(a['alignment']['conflictPreservation'], 0.0)
        self.assertEqual(b['alignment']['conflictPreservation'], 1.0)
        self.assertEqual(c['alignment']['conflictPreservation'], 1.0)
        self.assertEqual(a['governance']['staleCorrectness'], 0.0)
        self.assertEqual(b['governance']['staleCorrectness'], 1.0)
        self.assertEqual(c['governance']['staleCorrectness'], 1.0)
        self.assertEqual(a['executionHistory']['retentionRate'], 0.0)
        self.assertEqual(c['executionHistory']['retentionRate'], 1.0)

    def test_committed_results_match_fresh_evaluation(self):
        with tempfile.TemporaryDirectory() as tmp:
            fresh = write_results(DEFAULT_ROOT, Path(tmp))
            self.assertEqual(fresh, self.results)
            expected = DEFAULT_ROOT / 'expected'
            for name in ('results.json', 'results.md', 'SHA256SUMS'):
                self.assertEqual((Path(tmp) / name).read_text(),
                                 (expected / name).read_text(), name)

    def test_checksum_file_matches_results(self):
        expected = DEFAULT_ROOT / 'expected'
        sums = {}
        for line in (expected / 'SHA256SUMS').read_text().splitlines():
            digest, name = line.split('  ')
            sums[name] = digest
        self.assertEqual(sums['results.json'], sha256_file(expected / 'results.json'))
        self.assertEqual(sums['results.md'], sha256_file(expected / 'results.md'))


if __name__ == '__main__':
    unittest.main()
