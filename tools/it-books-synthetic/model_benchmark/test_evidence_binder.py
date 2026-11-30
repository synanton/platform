import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_mentions


class EvidenceBinderTest(unittest.TestCase):
    def test_unique_mention_resolves_to_canonical_span(self):
        text = 'RPC is used by a node.'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('RPC', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (0, 3))

    def test_repeated_text_is_ambiguous_and_not_guessed(self):
        text = 'node and node'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('node', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.AMBIGUOUS)
        self.assertEqual(bound[0].candidate_spans, [(0, 4), (9, 13)])
        self.assertIsNone(bound[0].canonical_start)

    def test_missing_text_is_not_found(self):
        text = 'RPC is used.'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('Raft', 'Algorithm')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.NOT_FOUND)

    def test_unknown_chunk_is_invalid(self):
        bound = bind_mentions('RPC', [Chunk('c1', 0, 3)], 'missing',
                              [ModelMention('RPC', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.INVALID_CHUNK)

    def test_utf16_offsets_account_for_surrogate_pairs(self):
        text = 'A😀RPC'
        bound = bind_mentions(text, [Chunk('c1', 0, 6)], 'c1',
                              [ModelMention('RPC', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (3, 6))

    def test_markdown_markup_is_not_included_in_span(self):
        text = 'A **RPC** is used.'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('RPC', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (4, 7))

    def test_table_cell_resolves_without_markup(self):
        text = '| Node | Meaning |\n| Message | Info |'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('Node', 'Concept'),
                               ModelMention('Message', 'Concept')])
        self.assertEqual([m.evidence_status for m in bound],
                         [EvidenceStatus.RESOLVED, EvidenceStatus.RESOLVED])
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (2, 6))
        self.assertEqual((bound[1].canonical_start, bound[1].canonical_end), (21, 28))

    def test_confidence_is_preserved(self):
        text = 'RPC is used.'
        bound = bind_mentions(text, [Chunk('c1', 0, len(text))], 'c1',
                              [ModelMention('RPC', 'Concept', 0.96)])
        self.assertEqual(bound[0].confidence, 0.96)

    def test_chunk_window_is_enforced(self):
        text = 'node node'
        bound = bind_mentions(text, [Chunk('c1', 0, 4)], 'c1',
                              [ModelMention('node', 'Concept')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (0, 4))


if __name__ == '__main__':
    unittest.main()
