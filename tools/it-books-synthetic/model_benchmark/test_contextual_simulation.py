import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from simulate_contextual_binding import simulate

ROOT = HERE.parents[2]
GOLD = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/gold-v2-adjudicated.json'
CANONICAL = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'
ATTRIBUTION = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/analysis/gpu7-glm-5.3-flash-attribution.json'


class ContextualSimulationTest(unittest.TestCase):
    def test_gold_derived_quotes_resolve_all_occurrences(self):
        result = simulate(json.loads(GOLD.read_text()), CANONICAL.read_text(),
                          json.loads(ATTRIBUTION.read_text()))
        self.assertEqual(result['lexicalOccurrences'], 50)
        self.assertEqual(result['resolved'], 50)
        self.assertEqual(result['ambiguous'], 0)
        self.assertEqual(result['previouslyAmbiguousCount'], 32)
        self.assertEqual(result['previouslyAmbiguousResolved'], 32)
        self.assertEqual(result['positiveResolved'], 44)
        self.assertEqual(result['positiveOccurrences'], 44)


if __name__ == '__main__':
    unittest.main()
