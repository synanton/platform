import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from analyze_semantic_run import attribute


def occ(oid, surface, typ, start, end, status='POSITIVE'):
    return {'occurrenceId': oid, 'surface': surface, 'semanticType': typ,
            'annotationStatus': status,
            'span': {'start': start, 'end': end}}


class AttributionTest(unittest.TestCase):
    def test_attribution_categories(self):
        gold = [
            occ('g1', 'RPC', 'Concept', 0, 3),
            occ('g2', 'node', 'Concept', 4, 8),
            occ('g3', 'node', 'Concept', 9, 13),
            occ('g4', 'Raft', 'Algorithm', 14, 18),
            occ('g5', 'message', 'Concept', 19, 26, 'OUT_OF_SCOPE'),
            occ('g6', 'RPC', 'Concept', 27, 30),
        ]
        details = [
            {'text': 'RPC', 'type': 'Algorithm', 'evidenceStatus': 'RESOLVED',
             'canonicalStart': 0, 'canonicalEnd': 3, 'candidateSpans': []},
            {'text': 'node', 'type': 'Concept', 'evidenceStatus': 'AMBIGUOUS',
             'canonicalStart': None, 'canonicalEnd': None,
             'candidateSpans': [[4, 8], [9, 13]]},
        ]
        result = attribute(gold, details)
        self.assertEqual(result['attributionCounts']['RESOLVED_WRONG_TYPE'], 1)
        self.assertEqual(result['attributionCounts']['BINDER_AMBIGUOUS_CORRECT_TYPE'], 2)
        self.assertEqual(result['attributionCounts']['MODEL_OCCURRENCE_OMISSION'], 1)
        self.assertEqual(result['attributionCounts']['OUT_OF_SCOPE_GOLD'], 1)
        self.assertEqual(result['positiveOccurrences'], 5)
        self.assertEqual(result['returnedMentions'], 2)
        self.assertEqual(result['resolvedMentions'], 1)
        self.assertEqual(result['typeAccuracyOnPositiveGoldMatchedMentions'], 0.0)
        self.assertEqual(result['typeAccuracyOnAllGoldMatchedMentions'], 0.0)


if __name__ == '__main__':
    unittest.main()
