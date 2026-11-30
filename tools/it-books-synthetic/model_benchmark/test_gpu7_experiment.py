import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from gpu7_glm_experiment import _usage_and_cost, _usage_fields, parse_jsonl


class ParseJsonlTest(unittest.TestCase):
    def test_valid_line(self):
        lines, fenced = parse_jsonl(
            '{"surface":"RPC","semanticType":"Concept","start":0,"end":3}\n')
        self.assertEqual(lines[0]['surface'], 'RPC')
        self.assertFalse(fenced)

    def test_fenced_line_is_marked(self):
        content = '```\n{"surface":"RPC","semanticType":"Algorithm","start":0,"end":3}\n```'
        lines, fenced = parse_jsonl(content)
        self.assertTrue(fenced)
        self.assertEqual(lines[0]['semanticType'], 'Algorithm')

    def test_extra_fields_are_rejected(self):
        with self.assertRaises(Exception):
            parse_jsonl('{"surface":"RPC","semanticType":"Concept","start":0,"end":3,"x":1}')

    def test_cost_from_usage(self):
        data = {'usage': {'prompt_tokens': 253, 'completion_tokens': 231}}
        input_tokens, output_tokens, cost = _usage_and_cost(data)
        self.assertEqual((input_tokens, output_tokens), (253, 231))
        self.assertAlmostEqual(cost, 0.00015345, places=10)

    def test_provider_reported_cost_wins(self):
        data = {'usage': {'prompt_tokens': 10, 'completion_tokens': 20, 'cost': 0.42}}
        self.assertAlmostEqual(_usage_and_cost(data)[2], 0.42)

    def test_failure_usage_fields_preserve_tokens_and_reasoning(self):
        data = {'usage': {'prompt_tokens': 817, 'completion_tokens': 4096,
                          'cost': 0.00217055,
                          'completion_tokens_details': {'reasoning_tokens': 4096}}}
        self.assertEqual(_usage_fields(data), (817, 4096, 0.00217055, 4096))


if __name__ == '__main__':
    unittest.main()
