import copy
import json
import shutil
import tempfile
import unittest
from pathlib import Path

from stage2_comparison import (
    DEFAULT_ROOT, REPO_ROOT, evaluate, load_manifest, sha256_file, write_results,
)


class Stage2ComparisonTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.results = evaluate(DEFAULT_ROOT)

    def _resolve(self, relative):
        candidate = DEFAULT_ROOT / relative
        return candidate if candidate.exists() else REPO_ROOT / relative

    def test_manifest_checksums_match(self):
        manifest = load_manifest(DEFAULT_ROOT)
        for relative, digest in manifest['inputChecksums'].items():
            self.assertEqual(sha256_file(self._resolve(relative)), digest)

    def test_historical_provenance_is_pinned(self):
        run = self.results['inputs']
        self.assertEqual(run['runId'], 'gpu7-gpt-6-luna-prompt-v2-8k')
        self.assertEqual(run['modelId'], 'gpt-6-luna')
        self.assertTrue(run['promptDigest'].startswith('sha256:'))
        self.assertTrue(run['schemaDigest'].startswith('sha256:'))
        self.assertEqual(run['approvalId'], 'AUTH-GPU7-GPT6LUNA-CTX-V3-20261201T115003Z')

    def test_a_reextraction_is_architectural_and_documented(self):
        a = self.results['arms']['A']
        self.assertIn('extraction context', a['rationale'])
        self.assertEqual(a['reExtractionEvents'], 1)
        self.assertFalse(a['reExtractionFree'])

    def test_conflict_records_retain_identity_evidence_and_provenance(self):
        records = {arm: {r['candidateId']: r for r in self.results['arms'][arm]['conflictRecords']}
                   for arm in ('A', 'B', 'C')}
        self.assertEqual(len(records['A']), 3)
        for candidate_id, a_record in records['A'].items():
            b_record = records['B'][candidate_id]
            c_record = records['C'][candidate_id]
            for field in ('occurrenceId', 'surface', 'span', 'proposedType', 'goldType',
                          'evidenceGeneration', 'projectionDigest'):
                self.assertEqual(a_record[field], b_record[field])
                self.assertEqual(a_record[field], c_record[field])
            self.assertFalse(a_record['preserved'])
            self.assertTrue(b_record['preserved'])
            self.assertTrue(c_record['preserved'])

    def test_candidate_accountability_is_complete(self):
        for arm, metrics in self.results['arms'].items():
            accountability = metrics['candidateAccountability']
            self.assertEqual(accountability['candidateCount'], 83, arm)
            self.assertEqual(accountability['accounted'], 83, arm)
            self.assertTrue(accountability['parity'], arm)

    def test_scoring_is_shared_baseline_not_comparative(self):
        self.assertEqual(self.results['scoringInterpretation']['status'],
                         'SHARED_BASELINE_NOT_COMPARATIVE')
        self.assertFalse(self.results['decision']['optionCWinner'])
        self.assertEqual(self.results['decision']['bVsC'], 'NOT_DISTINGUISHED_BY_STAGE_2')

    def test_historical_provenance_links_to_source_run_manifest(self):
        manifest = load_manifest(DEFAULT_ROOT)
        run_manifest = json.loads(self._resolve(manifest['inputs']['runManifest']).read_text())
        for key in ('runId', 'modelId', 'promptDigest', 'schemaDigest',
                    'configurationDigest', 'approvalId'):
            self.assertEqual(self.results['inputs'][key], run_manifest[key], key)
        self.assertEqual(self.results['inputs']['sourceRunManifestDigest'],
                         manifest['inputChecksums'][manifest['inputs']['runManifest']])
        audit = self.results['provenanceAudit']
        self.assertTrue(audit['mismatch'])
        self.assertEqual(audit['candidateEvidenceGenerationField'], 'gpu7-gpt-6-luna-context-v1')
        self.assertEqual(audit['runId'], 'gpu7-gpt-6-luna-prompt-v2-8k')

    def test_shared_candidate_baseline(self):
        shared = self.results['shared']
        self.assertEqual(shared['candidateCount'], 83)
        self.assertEqual(shared['goldLexicalOccurrences'], 44)
        self.assertEqual(shared['exactMatches'], 28)
        self.assertEqual(shared['exactSpanWrongType'], 3)
        self.assertEqual(shared['overlapOnly'], 11)
        self.assertEqual(shared['ambiguous'], 40)
        self.assertEqual(shared['outOfScope'], 1)
        self.assertEqual(shared['strictPrecision'], 0.666667)
        self.assertEqual(shared['recall'], 0.636364)
        self.assertEqual(shared['validUnannotated'], 0)

    def test_semantic_discovery_is_inconclusive(self):
        dimension = self.results['dimensions']['semanticDiscovery']
        self.assertEqual(dimension['status'], 'INCONCLUSIVE_SHARED_CANDIDATES')
        self.assertEqual(self.results['decision']['semanticComparison'], 'INCONCLUSIVE')
        self.assertEqual(self.results['decision']['stage3'], 'NOT_AUTHORIZED')

    def test_measured_architecture_behavior(self):
        a, b, c = (self.results['arms'][arm] for arm in ('A', 'B', 'C'))
        self.assertEqual(a['conflictsPreserved'], 0)
        self.assertEqual(b['conflictsPreserved'], 3)
        self.assertEqual(c['conflictsPreserved'], 3)
        self.assertFalse(a['reExtractionFree'])
        self.assertTrue(b['reExtractionFree'])
        self.assertTrue(c['reExtractionFree'])
        self.assertEqual(a['informationLoss'], 1)
        self.assertEqual(c['informationLoss'], 0)

    def test_dimensions_mark_missing_capabilities(self):
        dimensions = self.results['dimensions']
        self.assertEqual(dimensions['entityResolution']['status'], 'NOT_APPLICABLE')
        self.assertEqual(dimensions['derivedFacts']['status'], 'NOT_APPLICABLE')
        self.assertEqual(dimensions['executionHistory']['status'], 'NOT_CAPTURED')
        self.assertEqual(dimensions['alignment']['status'], 'MEASURED')
        self.assertEqual(dimensions['realignment']['status'], 'MEASURED')

    def test_results_are_deterministic(self):
        self.assertEqual(evaluate(DEFAULT_ROOT), evaluate(DEFAULT_ROOT))

    def test_clean_replay_from_manifest_inputs(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            shutil.copy(DEFAULT_ROOT / 'manifest.json', root / 'manifest.json')
            self.assertEqual(evaluate(root), self.results)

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
