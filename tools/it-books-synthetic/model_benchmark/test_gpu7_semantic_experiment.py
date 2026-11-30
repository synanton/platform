import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from gpu7_semantic_experiment import (
    CANONICAL, GOLD, ProtocolError, _usage_and_cost, assert_input_cap,
    bind_and_evaluate, build_payload, finalize_existing, input_upper_bound,
    parse_result, precall_estimate, validate_response,
)
from gold_v2 import load_gold_v2

SCHEMA = json.loads((HERE / 'contracts' / 'lexical-mentions-strict-v1.schema.json').read_text())


class PayloadTest(unittest.TestCase):
    def test_payload_has_structured_output_and_reasoning_controls(self):
        payload = build_payload('prompt', SCHEMA, 'chunk-1', 'RPC is used.')
        self.assertEqual(payload['max_tokens'], 16384)
        self.assertEqual(payload['response_format']['type'], 'json_schema')
        self.assertTrue(payload['response_format']['json_schema']['strict'])
        self.assertEqual(payload['thinking'], {'type': 'disabled'})
        self.assertEqual(payload['reasoning_effort'], 'low')
        self.assertIn('chunk_id: chunk-1', payload['messages'][1]['content'])

    def test_precall_estimate(self):
        self.assertAlmostEqual(precall_estimate(), 0.008792, places=6)

    def test_input_cap_is_checked_before_request(self):
        bound = input_upper_bound('abc', 'def')
        self.assertEqual(bound, 135)
        assert_input_cap('abc', 'def', cap=bound)
        with self.assertRaises(ProtocolError):
            assert_input_cap('abc', 'def', cap=bound - 1)

    def test_pinned_corpus_fits_input_cap(self):
        prompt = (HERE.parents[2] / 'docs/research/external-models/preflight/lexical-semantic-prompt-v1.txt').read_text()
        canonical = CANONICAL.read_text()
        assert_input_cap(prompt, canonical)


class ParseResultTest(unittest.TestCase):
    def _valid(self):
        return {'chunk_id': 'c1', 'mentions': [
            {'text': 'RPC', 'type': 'Concept', 'confidence': 0.9}]}

    def test_valid_result(self):
        self.assertEqual(parse_result(json.dumps(self._valid()), 'c1')['mentions'][0]['text'], 'RPC')

    def test_extra_fields_are_rejected(self):
        data = self._valid(); data['mentions'][0]['start'] = 0
        with self.assertRaises(ProtocolError):
            parse_result(json.dumps(data), 'c1')

    def test_missing_confidence_is_rejected(self):
        data = self._valid(); del data['mentions'][0]['confidence']
        with self.assertRaises(ProtocolError):
            parse_result(json.dumps(data), 'c1')

    def test_chunk_mismatch_is_rejected(self):
        with self.assertRaises(ProtocolError):
            parse_result(json.dumps(self._valid()), 'other')


class ResponseValidationTest(unittest.TestCase):
    def _data(self, content='{"chunk_id":"c1","mentions":[]}', finish='stop', reasoning=None):
        return {'choices': [{'finish_reason': finish,
                             'message': {'content': content, 'reasoning_content': reasoning}}],
                'usage': {'prompt_tokens': 10, 'completion_tokens': 20,
                          'completion_tokens_details': {'reasoning_tokens': 0}}}

    def test_null_content_is_rejected(self):
        with self.assertRaises(ProtocolError):
            validate_response(self._data(content=None), 'c1')

    def test_truncation_is_rejected(self):
        with self.assertRaises(ProtocolError):
            validate_response(self._data(finish='length'), 'c1')

    def test_exposed_reasoning_is_rejected(self):
        with self.assertRaises(ProtocolError):
            validate_response(self._data(reasoning='thinking'), 'c1')

    def test_valid_response(self):
        result, finish = validate_response(self._data(), 'c1')
        self.assertEqual(result['mentions'], [])
        self.assertEqual(finish, 'stop')

    def test_usage_prefers_provider_cost(self):
        tokens = _usage_and_cost({'usage': {'prompt_tokens': 1, 'completion_tokens': 2,
                                            'cost': 0.5,
                                            'completion_tokens_details': {'reasoning_tokens': 2}}})
        self.assertEqual(tokens, (1, 2, 0.5, 2))


class BinderIntegrationTest(unittest.TestCase):
    def test_unique_full_expression_resolves(self):
        gold = load_gold_v2(GOLD)
        canonical = CANONICAL.read_text()
        result = {'chunk_id': 'canonical-full', 'mentions': [
            {'text': 'Remote Procedure Call (RPC)', 'type': 'Concept', 'confidence': 0.9}]}
        candidates, evaluated, summary = bind_and_evaluate(gold, canonical, result)
        self.assertEqual(summary['resolved'], 1)
        self.assertEqual(summary['ambiguous'], 0)
        self.assertEqual(len(candidates), 1)
        self.assertEqual(candidates[0].surface, 'Remote Procedure Call (RPC)')


if __name__ == '__main__':
    unittest.main()


class ContractDigestTest(unittest.TestCase):
    def test_prompt_and_schema_digests_match_preflight(self):
        import hashlib
        from gpu7_semantic_experiment import (
            EXPECTED_PROMPT_DIGEST, EXPECTED_SCHEMA_DIGEST, PROMPT, SCHEMA,
        )
        self.assertEqual('sha256:' + hashlib.sha256(PROMPT.read_bytes()).hexdigest(),
                         EXPECTED_PROMPT_DIGEST)
        self.assertEqual('sha256:' + hashlib.sha256(SCHEMA.read_bytes()).hexdigest(),
                         EXPECTED_SCHEMA_DIGEST)



class FinalizeDeterminismTest(unittest.TestCase):
    def test_finalize_from_raw_is_deterministic_and_does_not_touch_raw(self):
        auth = 'AUTH-GPU7-E2-GPU7-GLM53F-SEM-20261130T113624Z'
        source = (HERE.parents[2] / 'evaluation/it-books/synthetic-ingestion-v1/'
                  'investigations/gold-v2/revision3/model-runs/'
                  'gpu7-glm-5.3-flash-semantic-v1')
        raws = ['provider-call-01-probe.json', 'provider-call-02-extraction.json']
        before = {name: (source / name).read_bytes() for name in raws}
        with tempfile.TemporaryDirectory() as td:
            first = Path(td) / 'first'
            second = Path(td) / 'second'
            first.mkdir()
            second.mkdir()
            for name in raws:
                shutil.copy2(source / name, first / name)
                shutil.copy2(source / name, second / name)
            finalize_existing(first, auth)
            finalize_existing(second, auth)
            names = sorted(p.name for p in first.iterdir())
            self.assertEqual(names, sorted(p.name for p in second.iterdir()))
            for name in names:
                self.assertEqual((first / name).read_bytes(), (second / name).read_bytes(), name)
        for name in raws:
            self.assertEqual((source / name).read_bytes(), before[name], name)
