import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from gpu7_luna_experiment import (
    CANONICAL, CHUNK_ID, GOLD, ProtocolError, _bind_and_evaluate, _manifest,
    _output_text, _usage_and_cost, assert_generation_identity, build_payload,
    input_upper_bound, load_gold_v2, parse_context_result, precall_estimate,
    validate_dataset,
)

SCHEMA = json.loads((HERE / 'contracts' / 'lexical-mentions-context-v1.schema.json').read_text())


class LunaContractTest(unittest.TestCase):
    def test_occurrence_prompt_digest(self):
        import hashlib
        from gpu7_luna_experiment import OCCURRENCE_PROMPT, EXPECTED_OCCURRENCE_PROMPT_DIGEST
        self.assertEqual('sha256:' + hashlib.sha256(OCCURRENCE_PROMPT.read_bytes()).hexdigest(),
                         EXPECTED_OCCURRENCE_PROMPT_DIGEST)

    def test_prompt_v2_digest(self):
        import hashlib
        from gpu7_luna_experiment import PROMPT_V2, EXPECTED_PROMPT_V2_DIGEST
        self.assertEqual('sha256:' + hashlib.sha256(PROMPT_V2.read_bytes()).hexdigest(),
                         EXPECTED_PROMPT_V2_DIGEST)


class GenerationIdentityTest(unittest.TestCase):
    def test_matching_generation_passes(self):
        assert_generation_identity('run-a', 'run-a', ['run-a', 'run-a'])

    def test_run_generation_mismatch_fails(self):
        with self.assertRaises(ProtocolError):
            assert_generation_identity('run-a', 'run-b')

    def test_candidate_generation_mismatch_fails(self):
        with self.assertRaises(ProtocolError):
            assert_generation_identity('run-a', 'run-a', ['run-a', 'run-b'])

    def test_bind_uses_pinned_generation(self):
        gold = load_gold_v2(GOLD)
        canonical = CANONICAL.read_text()
        result = {'chunk_id': CHUNK_ID, 'mentions': [{
            'text': 'node', 'type': 'Concept', 'confidence': 0.9,
            'evidence_quote': 'A **node** is an independent computing participant'}]}
        candidates, _, _ = _bind_and_evaluate(gold, canonical, result, 'run-a')
        self.assertTrue(candidates)
        self.assertTrue(all(c.evidence['extractionGeneration'] == 'run-a' for c in candidates))

    def test_manifest_records_generation(self):
        gold = load_gold_v2(GOLD)
        manifest = _manifest(gold, validate_dataset(gold), 'sha256:' + '1' * 64,
                             'sha256:' + '2' * 64, 'auth', 'run-a', [], 0.0,
                             'BLOCKED', gold['source']['canonicalProjection']['digest'])
        self.assertEqual(manifest['extractionGeneration'], 'run-a')


class LunaPayloadTest(unittest.TestCase):
    def test_responses_payload(self):
        payload = build_payload('prompt', SCHEMA, 'canonical-full', 'RPC is used.')
        self.assertEqual(payload['model'], 'gpt-6-luna')
        self.assertEqual(payload['max_output_tokens'], 16384)
        self.assertEqual(payload['reasoning'], {'effort': 'none'})
        self.assertEqual(payload['text']['format']['type'], 'json_schema')
        self.assertTrue(payload['text']['format']['strict'])
        self.assertIn('chunk_id: canonical-full', payload['input'][1]['content'][0]['text'])

    def test_input_cap_and_precall(self):
        self.assertEqual(input_upper_bound('abc', 'def'), 135)
        self.assertAlmostEqual(precall_estimate(), 0.008992, places=6)


class LunaParseTest(unittest.TestCase):
    def _valid(self):
        return {'chunk_id': 'c1', 'mentions': [{
            'text': 'RPC', 'type': 'Concept', 'confidence': 0.9,
            'evidence_quote': 'RPC is used'}]}

    def test_valid_context_result(self):
        parsed = parse_context_result(json.dumps(self._valid()), 'c1')
        self.assertEqual(parsed['mentions'][0]['evidence_quote'], 'RPC is used')

    def test_missing_quote_is_rejected(self):
        data = self._valid(); del data['mentions'][0]['evidence_quote']
        with self.assertRaises(ProtocolError):
            parse_context_result(json.dumps(data), 'c1')

    def test_output_text(self):
        data = {'status': 'completed', 'output': [{'type': 'message', 'content': [
            {'type': 'output_text', 'text': '{"chunk_id":"c1","mentions":[]}'}]}]}
        text, status, reasoning = _output_text(data)
        self.assertIn('chunk_id', text)
        self.assertEqual(status, 'completed')
        self.assertEqual(reasoning, 0)

    def test_incomplete_is_rejected(self):
        with self.assertRaises(ProtocolError):
            _output_text({'status': 'incomplete', 'incomplete_details': {'reason': 'max_output_tokens'}})

    def test_exposed_reasoning_is_rejected(self):
        with self.assertRaises(ProtocolError):
            _output_text({'status': 'completed', 'output': [
                {'type': 'reasoning', 'summary': [{'text': 'thinking'}]},
                {'type': 'message', 'content': [{'type': 'output_text', 'text': '{}'}]}]})

    def test_usage_and_cost(self):
        data = {'usage': {'input_tokens': 100, 'output_tokens': 50,
                          'output_tokens_details': {'reasoning_tokens': 0},
                          'cost': 0.000123}}
        self.assertEqual(_usage_and_cost(data), (100, 50, 0.000123, 0))


if __name__ == '__main__':
    unittest.main()


class ApprovalBoundaryTest(unittest.TestCase):
    def _approval(self, **overrides):
        base = {
            'status': 'APPROVED',
            'experiment_id': 'E2-GPU7-GPT6LUNA-CTX-V3',
            'authorization_id': 'test-auth',
            'provider': 'opencode',
            'model': 'gpt-6-luna',
            'canonical_model_id': 'openai/gpt-6-luna',
            'api': 'responses',
            'base_url': 'https://opencode.ai/inference/openai/v1',
            'calls_max': 2,
            'input_tokens_max': 8000,
            'output_tokens_max': 16384,
            'spend_usd_max': 0.25,
            'fallback': 'NONE',
            'reasoning_effort': 'none',
            'evaluation': {'dataset_digest': 'sha256:' + 'a' * 64,
                           'scope': 'LEXICAL_ONLY'},
            'preflight': {'prompt_sha256': 'b' * 64, 'schema_sha256': 'c' * 64,
                          'canonical_sha256': 'd' * 64},
        }
        base.update(overrides)
        return base

    def _write(self, td, data):
        import yaml
        path = Path(td) / 'approval.yaml'
        path.write_text(yaml.safe_dump(data))
        return path

    def test_matching_approval_passes(self):
        import tempfile
        from gpu7_luna_experiment import verify_v3_approval
        with tempfile.TemporaryDirectory() as td:
            path = self._write(td, self._approval())
            result = verify_v3_approval(path, 'sha256:' + 'b' * 64,
                                        'sha256:' + 'c' * 64,
                                        'sha256:' + 'd' * 64,
                                        'sha256:' + 'a' * 64)
        self.assertEqual(result['authorization_id'], 'test-auth')

    def test_missing_or_non_approved_artifact_fails(self):
        import tempfile
        from gpu7_luna_experiment import ApprovalError, verify_v3_approval
        with tempfile.TemporaryDirectory() as td:
            with self.assertRaises(ApprovalError):
                verify_v3_approval(Path(td) / 'missing.yaml', 'sha256:' + 'b' * 64,
                                   'sha256:' + 'c' * 64, 'sha256:' + 'd' * 64,
                                   'sha256:' + 'a' * 64)
            path = self._write(td, self._approval(status='DENY'))
            with self.assertRaises(ApprovalError):
                verify_v3_approval(path, 'sha256:' + 'b' * 64,
                                   'sha256:' + 'c' * 64, 'sha256:' + 'd' * 64,
                                   'sha256:' + 'a' * 64)

    def test_mismatched_experiment_configuration_fails(self):
        import tempfile
        from gpu7_luna_experiment import ApprovalError, verify_v3_approval
        with tempfile.TemporaryDirectory() as td:
            path = self._write(td, self._approval(input_tokens_max=4000))
            with self.assertRaises(ApprovalError):
                verify_v3_approval(path, 'sha256:' + 'b' * 64,
                                   'sha256:' + 'c' * 64, 'sha256:' + 'd' * 64,
                                   'sha256:' + 'a' * 64)
