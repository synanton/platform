import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))

from dry_run import run_dry_run, synthetic_candidates, synthetic_gold, CANONICAL  # noqa: E402
from manifest import ManifestError, validate_manifest  # noqa: E402
from v6a_eval import EvaluationMode, LexicalEvaluator  # noqa: E402
from dry_run import synthetic_inventory  # noqa: E402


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
        return {
            'schemaVersion': 'knowledge-annotation-v1',
            'datasetStatus': status,
            'occurrences': [
                {'occurrenceId': 'gold2:occ:1', 'surface': 'RPC', 'semanticType': 'Concept',
                 'producerTrack': 'LEXICAL', 'annotationStatus': 'POSITIVE',
                 'reviewStatus': 'HUMAN_ADJUDICATED', 'span': {'start': 0, 'end': 3}},
                {'occurrenceId': 'gold2:occ:2', 'surface': 'Message passing',
                 'semanticType': 'Concept', 'producerTrack': 'LEXICAL',
                 'annotationStatus': 'AMBIGUOUS', 'reviewStatus': 'HUMAN_ADJUDICATED',
                 'span': {'start': 4, 'end': 19}},
            ],
        }

    def test_only_adjudicated_positive_gold_becomes_expected(self):
        from gold_v2 import GoldV2Error, lexical_gold, lexical_inventory, load_gold_v2
        with tempfile.TemporaryDirectory() as td:
            path = Path(td) / 'gold.json'
            path.write_text(json.dumps(self._dataset()))
            dataset = load_gold_v2(path)
        gold = lexical_gold(dataset)
        self.assertEqual([m['id'] for m in gold['mentions']], ['gold2:occ:1'])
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
