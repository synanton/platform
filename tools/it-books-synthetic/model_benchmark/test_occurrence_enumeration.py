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


class AliasDeduplicationTest(unittest.TestCase):
    def test_concept_level_alias_dedup_loses_occurrence(self):
        from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_contextual_mentions
        text = 'RPC is used. Remote Procedure Call is used.'
        chunk = Chunk('c1', 0, len(text))
        gold = [(0, 3, 'RPC', 'Concept'), (13, 34, 'Remote Procedure Call', 'Concept')]
        complete = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC is used.'),
             ModelMention('Remote Procedure Call', 'Concept', 0.9,
                          'Remote Procedure Call is used.')])
        dedup = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC is used.')])
        self.assertEqual([m.evidence_status for m in complete],
                         [EvidenceStatus.RESOLVED, EvidenceStatus.RESOLVED])
        self.assertEqual(len(dedup), 1)
        matched = {(m.canonical_start, m.canonical_end) for m in complete
                   if m.evidence_status is EvidenceStatus.RESOLVED}
        self.assertEqual(matched, {(0, 3), (13, 34)})
