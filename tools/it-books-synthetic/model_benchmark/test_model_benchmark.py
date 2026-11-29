import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))

TOOLS = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(TOOLS / 'knowledge-annotation'))
from occurrence_identity import occurrence_id  # noqa: E402
from validate_gold_v2 import dataset_digest  # noqa: E402
from dry_run import run_dry_run, synthetic_candidates, synthetic_gold, CANONICAL  # noqa: E402
from manifest import ManifestError, validate_manifest  # noqa: E402
from v6a_eval import EvaluationMode, LexicalEvaluator  # noqa: E402
from dry_run import synthetic_inventory  # noqa: E402
from track_eval import OccurrenceTrackEvaluator  # noqa: E402
from v6a_eval import AnnotationStatus, Candidate, Occurrence, Span  # noqa: E402
from replay_gold_v2 import run_replay  # noqa: E402

REPO = Path(__file__).resolve().parents[3]
GOLD_REV3 = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/gold-v2-adjudicated.json'
CAND_REV3 = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/candidate-inventory.json'
CANONICAL_REV3 = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'
REV3_DIGEST = 'sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916'


def sha(value):
    return 'sha256:' + hashlib.sha256(value.encode()).hexdigest()


def synthetic_manifest():
    return {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'test',
        'profile': 'SYNTHETIC',
        'provider': 'synthetic',
        'modelId': 'synthetic',
        'modelRevision': 'v1',
        'runtime': 'python',
        'quantization': 'none',
        'corpusDigest': sha('corpus'),
        'promptDigest': sha('prompt'),
        'schemaDigest': sha('schema'),
        'evaluatorVersion': 'v6a-layered-v1',
        'configurationDigest': sha('config'),
        'harnessVersion': 'model-benchmark-dry-run-v1',
        'createdAt': '2026-11-29T00:00:00Z',
    }


class ManifestTest(unittest.TestCase):
    def test_synthetic_profile_passes(self):
        self.assertEqual(validate_manifest(synthetic_manifest())['profile'], 'SYNTHETIC')

    def test_gpu_profiles_require_hardware_identity(self):
        for profile in ('GPU5', 'GPU7', 'EXTERNAL_VM'):
            manifest = synthetic_manifest()
            manifest['profile'] = profile
            with self.assertRaises(ManifestError):
                validate_manifest(manifest)

    def test_secret_material_rejected(self):
        for mutate in (
            lambda m: m.__setitem__('api_key', 'x'),
            lambda m: m.__setitem__('nested', {'client_secret': 'x'}),
            lambda m: m.__setitem__('note', 'Bearer abc123'),
            lambda m: m.__setitem__('note', 'sk-abcdefghijklmnopqrstuvwx'),
        ):
            manifest = synthetic_manifest()
            mutate(manifest)
            with self.assertRaises(ManifestError):
                validate_manifest(manifest)


class DryRunGateTest(unittest.TestCase):
    def test_all_required_categories_are_reported(self):
        result = LexicalEvaluator().evaluate(
            synthetic_gold(), synthetic_candidates(), CANONICAL, 'v1',
            synthetic_inventory(), EvaluationMode.SELECTED_OCCURRENCE)
        categories = [f.category.value for f in result.findings]
        self.assertEqual(categories.count('EXACT_MATCH'), 2)
        self.assertEqual(categories.count('EXACT_SPAN_WRONG_TYPE'), 1)
        self.assertEqual(categories.count('OVERLAP_ONLY'), 1)
        self.assertEqual(categories.count('EVIDENCE_INVALID'), 2)
        self.assertEqual(categories.count('DUPLICATE'), 1)
        self.assertEqual(categories.count('AMBIGUOUS'), 1)

    def test_run_writes_separate_artifacts_and_checksums(self):
        with tempfile.TemporaryDirectory() as td:
            out = Path(td) / 'run'
            record = run_dry_run(out)
            self.assertTrue((out / 'raw-candidates.json').exists())
            self.assertTrue((out / 'evaluated-results.json').exists())
            self.assertTrue((out / 'manifest.json').exists())
            sums = (out / 'SHA256SUMS').read_text().splitlines()
            self.assertEqual(len(sums), 3)
            self.assertEqual(record['artifacts']['rawCandidates'],
                             'sha256:' + hashlib.sha256((out / 'raw-candidates.json').read_bytes()).hexdigest())
            for line in sums:
                expected, name = line.split('  ', 1)
                self.assertEqual(expected, hashlib.sha256((out / name).read_bytes()).hexdigest())

    def test_replay_is_deterministic_and_overwrite_is_refused(self):
        with tempfile.TemporaryDirectory() as td:
            first, second = Path(td) / 'a', Path(td) / 'b'
            run_dry_run(first)
            run_dry_run(second)
            self.assertEqual((first / 'raw-candidates.json').read_bytes(),
                             (second / 'raw-candidates.json').read_bytes())
            self.assertEqual((first / 'evaluated-results.json').read_bytes(),
                             (second / 'evaluated-results.json').read_bytes())
            first_manifest = json.loads((first / 'manifest.json').read_text())
            second_manifest = json.loads((second / 'manifest.json').read_text())
            self.assertEqual(first_manifest['artifacts'], second_manifest['artifacts'])
            with self.assertRaises(FileExistsError):
                run_dry_run(first)

    def test_provider_label_does_not_change_evaluation(self):
        with tempfile.TemporaryDirectory() as td:
            regex_dir, model_dir = Path(td) / 'regex', Path(td) / 'model'
            run_dry_run(regex_dir, provider='regex-reference', model_id='regex')
            run_dry_run(model_dir, provider='model-provider', model_id='qwen')
            self.assertEqual((regex_dir / 'evaluated-results.json').read_bytes(),
                             (model_dir / 'evaluated-results.json').read_bytes())


if __name__ == '__main__':
    unittest.main()


class GoldV2AdapterTest(unittest.TestCase):
    def _dataset(self, status='ADJUDICATED'):
        digest = 'sha256:' + '1' * 64
        canonical_id = 'ct-v1:' + digest
        projection = {
            'projectionId': 'p1', 'contractId': 'c1', 'contractVersion': '1',
            'digest': digest, 'canonicalTextId': canonical_id,
        }

        def occurrence(surface, start, end, annotation_status):
            return {
                'occurrenceId': occurrence_id('doc', 'markdown', digest, 'v1', digest,
                                              'LEXICAL', start, end, surface),
                'sourceDocumentId': 'doc',
                'sourceFormat': 'markdown',
                'canonicalIdentity': projection,
                'span': {'start': start, 'end': end,
                         'unit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN'},
                'surface': surface,
                'semanticType': 'Concept',
                'producerTrack': 'LEXICAL',
                'annotationStatus': annotation_status,
                'reviewStatus': 'HUMAN_ADJUDICATED',
                'evidence': {'kind': 'EXACT', 'canonicalSlice': surface},
                'provenance': {'annotator': 'HUMAN', 'reviewer': 'test',
                               'recordedAt': '2026-11-29T00:00:00Z',
                               'reviewedAt': '2026-11-29T00:00:00Z'},
            }

        doc = {
            'schemaVersion': 'knowledge-annotation-v1',
            'datasetId': 'adapter-test',
            'datasetVersion': '1.0.0',
            'datasetRevision': 1,
            'datasetStatus': status,
            'ontology': {'ontologyId': 'it-books', 'releaseId': 'r1',
                         'releaseDigest': '2' * 64},
            'source': {'documentId': 'doc', 'sourceFormat': 'markdown',
                       'mediaType': 'text/markdown', 'sourceDigest': digest,
                       'sourceVersion': 'v1'},
            'annotationPolicy': {
                'spanUnit': 'UTF16_CODE_UNIT', 'boundary': 'HALF_OPEN',
                'normalization': 'NFC', 'lineEndings': 'LF',
                'scope': {'sourceScope': 'test', 'includedTracks': ['LEXICAL']},
            },
            'occurrences': [
                occurrence('RPC', 0, 3, 'POSITIVE'),
                occurrence('Message passing', 4, 19, 'AMBIGUOUS'),
            ],
        }
        doc['datasetDigest'] = dataset_digest(doc)
        return doc

    def test_only_adjudicated_positive_gold_becomes_expected(self):
        from gold_v2 import GoldV2Error, lexical_gold, lexical_inventory, load_gold_v2
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / 'gold.json'
            path.write_text(json.dumps(self._dataset()))
            dataset = load_gold_v2(path)
        gold = lexical_gold(dataset)
        self.assertEqual([m['id'] for m in gold['mentions']],
                         [dataset['occurrences'][0]['occurrenceId']])
        inventory = lexical_inventory(dataset)
        self.assertEqual([o.annotation_status.value for o in inventory], ['POSITIVE', 'AMBIGUOUS'])

    def test_candidate_dataset_is_rejected(self):
        from gold_v2 import GoldV2Error, load_gold_v2
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / 'gold.json'
            path.write_text(json.dumps(self._dataset(status='CANDIDATE')))
            with self.assertRaises(GoldV2Error):
                load_gold_v2(path)


class OfflineDemoTest(unittest.TestCase):
    def test_adjudicated_fixture_replays_end_to_end(self):
        from offline_demo import run_offline_demo
        with tempfile.TemporaryDirectory() as td:
            check = run_offline_demo(Path(td))
        self.assertEqual(check['status'], 'PASS')
        self.assertEqual(check['goldDatasetStatus'], 'ADJUDICATED')
        self.assertGreater(check['goldOccurrences'], check['expectedLexicalOccurrences'])
        self.assertEqual(check['categoryCounts']['EXACT_MATCH'], 2)
        self.assertEqual(check['categoryCounts']['EXACT_SPAN_WRONG_TYPE'], 1)
        self.assertEqual(check['categoryCounts']['INVALID_CANDIDATE'], 1)
        self.assertEqual(check['categoryCounts']['AMBIGUOUS'], 1)
        self.assertEqual(check['categoryCounts']['OUT_OF_SCOPE'], 1)
        self.assertTrue(check['checksumsVerified'])
        self.assertTrue(all(check['identical'].values()))



class GoldV2DigestTest(unittest.TestCase):
    def test_tampered_digest_is_rejected(self):
        from gold_v2 import GoldV2Error, load_gold_v2
        dataset = GoldV2AdapterTest()._dataset()
        dataset['datasetDigest'] = 'sha256:' + '0' * 64
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / 'gold.json'
            path.write_text(json.dumps(dataset))
            with self.assertRaises(GoldV2Error):
                load_gold_v2(path)


class TrackEvaluatorTest(unittest.TestCase):
    def test_structural_wrong_type_and_invalid_evidence(self):
        gold = [Occurrence('g1', 'Preface', 'Section', Span(0, 7),
                           AnnotationStatus.POSITIVE, 'structural')]
        wrong = Candidate('c1', 'Preface', 'Book', producer_track='structural',
                          document_span=Span(0, 7),
                          evidence={'sourceVersionId': 'v1',
                                    'extractionGeneration': 'g',
                                    'projectionDigest': 'sha256:' + 'a' * 64})
        invalid = Candidate('c2', 'Out', 'Section', producer_track='structural',
                            document_span=Span(100, 103),
                            evidence={'sourceVersionId': 'v1',
                                      'extractionGeneration': 'g',
                                      'projectionDigest': 'sha256:' + 'a' * 64})
        result = OccurrenceTrackEvaluator().evaluate(
            'STRUCTURAL', gold, [wrong, invalid], 'Preface',
            'v1', [gold[0]])
        categories = [f.category.value for f in result.findings]
        self.assertIn('EXACT_SPAN_WRONG_TYPE', categories)
        self.assertIn('EVIDENCE_INVALID', categories)
        self.assertEqual(result.outcome.value, 'FAIL')


class ScopeReplayTest(unittest.TestCase):
    def test_all_tracks_and_lexical_only_are_explicit(self):
        with tempfile.TemporaryDirectory() as td:
            all_dir = Path(td) / 'all'
            check = run_replay(GOLD_REV3, CAND_REV3, CANONICAL_REV3, all_dir,
                               scope='ALL_TRACKS', expected_digest=REV3_DIGEST)
            self.assertEqual(check['status'], 'PASS')
            self.assertEqual(check['evaluationScope'], 'ALL_TRACKS')
            self.assertEqual(check['tracksEvaluated'], ['STRUCTURAL', 'METADATA', 'LEXICAL'])
            self.assertEqual(check['tracksDeferred'], [])
            self.assertEqual(check['evaluatedOutcome'], 'PASS')
            self.assertTrue(check['checksumsVerified'])
            self.assertTrue(all(check['identical'].values()))
            self.assertEqual(check['trackSummaries']['LEXICAL']['metrics']['goldLexicalOccurrences'], 44)
            self.assertEqual(check['trackSummaries']['LEXICAL']['metrics']['exactSpanTypeMatches'], 44)
            self.assertEqual(check['trackSummaries']['LEXICAL']['metrics']['outOfScope'], 6)
            self.assertEqual(check['trackSummaries']['STRUCTURAL']['metrics']['goldOccurrences'], 14)
            self.assertEqual(check['trackSummaries']['METADATA']['metrics']['goldOccurrences'], 6)
            manifest = json.loads((all_dir / 'run-a' / 'manifest.json').read_text())
            self.assertEqual(manifest['goldDatasetDigest'], REV3_DIGEST)
            self.assertEqual(manifest['producer']['kind'], 'DETERMINISTIC_RULE')
            self.assertEqual(manifest['promptProvenance']['kind'], 'NONE')

            lexical_dir = Path(td) / 'lexical'
            lexical = run_replay(GOLD_REV3, CAND_REV3, CANONICAL_REV3, lexical_dir,
                                 scope='LEXICAL_ONLY', expected_digest=REV3_DIGEST)
            self.assertEqual(lexical['evaluationScope'], 'LEXICAL_ONLY')
            self.assertEqual(lexical['tracksEvaluated'], ['LEXICAL'])
            self.assertEqual(lexical['tracksDeferred'], ['STRUCTURAL', 'METADATA'])
            self.assertEqual(lexical['evaluatedOutcome'], 'PASS')
            self.assertEqual(set(lexical['trackSummaries']), {'LEXICAL'})
            self.assertEqual(lexical['trackSummaries']['LEXICAL']['metrics']['goldLexicalOccurrences'], 44)
            self.assertEqual(lexical['trackSummaries']['LEXICAL']['metrics']['outOfScope'], 6)

    def test_expected_digest_mismatch_is_rejected(self):
        with tempfile.TemporaryDirectory() as td:
            with self.assertRaisesRegex(ValueError, 'gold digest mismatch'):
                run_replay(GOLD_REV3, CAND_REV3, CANONICAL_REV3, Path(td),
                           scope='ALL_TRACKS', expected_digest='sha256:' + '0' * 64)



class CanonicalDigestTest(unittest.TestCase):
    def test_canonical_bytes_are_checked(self):
        with tempfile.TemporaryDirectory() as td:
            bad = Path(td) / 'canonical.txt'
            bad.write_text('wrong canonical text')
            with self.assertRaisesRegex(ValueError, 'canonical digest mismatch'):
                run_replay(GOLD_REV3, CAND_REV3, bad, Path(td) / 'out',
                           scope='ALL_TRACKS')


class BenchmarkReportTest(unittest.TestCase):
    def test_report_matches_scope_and_digest_evidence(self):
        path = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/replay-benchmark/report.json'
        report = json.loads(path.read_text())
        self.assertEqual(report['gold']['datasetDigest'], REV3_DIGEST)
        self.assertEqual(report['provenance']['producer']['kind'], 'DETERMINISTIC_RULE')
        self.assertEqual(report['provenance']['promptProvenance']['kind'], 'NONE')
        all_tracks = report['scopes']['ALL_TRACKS']
        lexical_only = report['scopes']['LEXICAL_ONLY']
        self.assertEqual(all_tracks['tracksDeferred'], [])
        self.assertEqual(lexical_only['tracksDeferred'], ['STRUCTURAL', 'METADATA'])
        self.assertEqual(lexical_only['tracksEvaluated'], ['LEXICAL'])
        self.assertEqual(set(lexical_only['trackSummaries']), {'LEXICAL'})
        self.assertEqual(all_tracks['trackSummaries']['LEXICAL']['metrics']['goldLexicalOccurrences'], 44)
        self.assertEqual(all_tracks['trackSummaries']['LEXICAL']['metrics']['outOfScope'], 6)
        self.assertEqual(all_tracks['trackSummaries']['LEXICAL']['metrics']['exactSpanTypeMatches'], 44)
        self.assertTrue(all_tracks['checksumsVerified'])
        self.assertTrue(lexical_only['checksumsVerified'])


class PreflightDigestTest(unittest.TestCase):
    def test_prompt_and_schema_digests_match_preflight(self):
        import hashlib
        preflight = REPO / 'docs/research/external-models/preflight'
        expected = {
            'lexical-extraction-prompt-v1.txt':
                'sha256:8070c007c3e885e250353422393f3783e74ce718932121750980fc3a2e3fd515',
            'lexical-candidate.schema.json':
                'sha256:a7c027544f0991a794b07601d33c9e5f6ae87e40ced9c743bf1fb8d534d37e74',
        }
        for name, digest in expected.items():
            actual = 'sha256:' + hashlib.sha256((preflight / name).read_bytes()).hexdigest()
            self.assertEqual(actual, digest, name)
