import json
import unittest
from pathlib import Path

from review_packet import build_packet, coverage_report, context_window, uncovered_ranges

ROOT = Path(__file__).resolve().parents[2]
DATASET = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json'
CANONICAL = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'


class ReviewPacketTest(unittest.TestCase):
    def test_context_window_marks_and_clamps(self):
        text = 'abcdefghij'
        self.assertEqual(context_window(text, 4, 6, 2), 'cd[ef]gh')
        self.assertEqual(context_window(text, 0, 2, 5), '[ab]cdefg')

    def test_uncovered_ranges_merges_overlaps(self):
        self.assertEqual(uncovered_ranges([(2, 4), (3, 6), (8, 9)], 10),
                         [[0, 2], [6, 8], [9, 10]])

    def test_packet_and_coverage_from_seed_inventory(self):
        dataset = json.loads(DATASET.read_text())
        canonical = CANONICAL.read_text()
        rows = build_packet(dataset, canonical)
        self.assertEqual(len(rows), 58)
        self.assertTrue(all('[' in row['context'] and ']' in row['context'] for row in rows))
        report = coverage_report(dataset, canonical)
        self.assertEqual(report['trackCounts'], {'LEXICAL': 44, 'METADATA': 1, 'STRUCTURAL': 13})
        self.assertEqual(report['datasetStatus'], 'CANDIDATE')
        self.assertTrue(report['tracks']['LEXICAL']['gapRanges'])
        self.assertGreater(report['tracks']['LEXICAL']['coveredChars'], 0)


if __name__ == '__main__':
    unittest.main()


class ReviewProposalPacketTest(unittest.TestCase):
    def test_proposal_fields_are_merged_into_packet(self):
        dataset = json.loads(DATASET.read_text())
        canonical = CANONICAL.read_text()
        first = dataset['occurrences'][0]
        proposal = {'decisions': [{
            'occurrenceId': first['occurrenceId'],
            'annotationStatus': 'POSITIVE',
            'confidence': 'HIGH',
            'rationale': 'explicit heading',
            'sourceContext': '[' + first['surface'] + ']',
        }]}
        rows = build_packet(dataset, canonical, proposal=proposal)
        self.assertEqual(rows[0]['proposedStatus'], 'POSITIVE')
        self.assertEqual(rows[0]['confidence'], 'HIGH')
        self.assertEqual(rows[0]['rationale'], 'explicit heading')
        self.assertEqual(rows[0]['sourceContext'], '[' + first['surface'] + ']')
