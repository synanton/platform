import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from diagnose_occurrence_enumeration import run


class OccurrenceEnumerationTest(unittest.TestCase):
    def test_representative_only_and_complete_variants(self):
        result = run()
        rep = result['variants']['representative_only']
        complete = result['variants']['occurrence_complete']
        self.assertEqual(result['fixtureOccurrences'], 11)
        self.assertLess(rep['candidateRecall'], complete['candidateRecall'])
        self.assertEqual(rep['additionalOccurrenceRecall'], 0.0)
        self.assertEqual(complete['candidateRecall'], 1.0)
        self.assertEqual(complete['additionalOccurrenceRecall'], 1.0)
        self.assertEqual(complete['typeAccuracyOnResolved'], 1.0)
        self.assertEqual(complete['evidenceResolutionRate'], 1.0)
        self.assertEqual(complete['falsePositives'], 0)

    def test_invalid_quote_is_not_counted(self):
        invalid = run()['variants']['invalid_quote']
        self.assertEqual(invalid['resolved'], 0)
        self.assertEqual(invalid['candidateRecall'], 0.0)
        self.assertEqual(invalid['statuses'], {'QUOTE_NOT_FOUND': 1})


if __name__ == '__main__':
    unittest.main()
