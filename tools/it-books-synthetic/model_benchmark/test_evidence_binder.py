import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from evidence_binder import (
    Chunk, EvidenceStatus, ModelMention, bind_contextual_mentions, bind_mentions,
)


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



class ContextualEvidenceBinderTest(unittest.TestCase):
    def test_unique_quote_disambiguates_repeated_surface(self):
        text = 'RPC first; RPC second.'
        chunk = Chunk('c1', 0, len(text))
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC second')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (11, 14))
        self.assertEqual(bound[0].quote_span, (11, 21))

    def test_repeated_quote_is_ambiguous(self):
        text = 'node x; node x'
        chunk = Chunk('c1', 0, len(text))
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('node', 'Concept', 0.9, 'node x')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.AMBIGUOUS)
        self.assertEqual(len(bound[0].quote_candidate_spans), 2)

    def test_missing_quote_is_rejected(self):
        bound = bind_contextual_mentions(
            'RPC is used.', [Chunk('c1', 0, 11)], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, None)])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.QUOTE_NOT_FOUND)

    def test_quote_not_in_source_is_rejected(self):
        bound = bind_contextual_mentions(
            'RPC is used.', [Chunk('c1', 0, 11)], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'not in source')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.QUOTE_NOT_FOUND)

    def test_text_must_be_inside_quote(self):
        bound = bind_contextual_mentions(
            'RPC is used.', [Chunk('c1', 0, 11)], 'c1',
            [ModelMention('Raft', 'Algorithm', 0.9, 'RPC is used')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.TEXT_NOT_IN_QUOTE)

    def test_target_repeated_inside_quote_is_ambiguous(self):
        text = 'a node node b'
        bound = bind_contextual_mentions(
            text, [Chunk('c1', 0, len(text))], 'c1',
            [ModelMention('node', 'Concept', 0.9, 'node node')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.AMBIGUOUS)
        self.assertEqual(len(bound[0].candidate_spans), 2)

    def test_markdown_and_unicode_quote(self):
        text = 'A 😀 **RPC** is used.'
        chunk = Chunk('c1', 0, len(text.encode('utf-16-le')) // 2)
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'A 😀 **RPC** is used')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (7, 10))


class ContextualBinderEdgeCaseTest(unittest.TestCase):
    def test_unicode_normalization_is_not_applied(self):
        text = 'caf\u00e9 RPC is used.'
        chunk = Chunk('c1', 0, len(text.encode('utf-16-le')) // 2)
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'cafe\u0301 RPC is used')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.QUOTE_NOT_FOUND)

    def test_quote_spanning_chunk_boundary_is_rejected(self):
        text = 'RPC is used.'
        chunk = Chunk('c1', 0, 3)
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC is used')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.QUOTE_NOT_FOUND)

    def test_quote_outside_supplied_chunk_is_rejected(self):
        text = 'RPC first; RPC second.'
        chunk = Chunk('c1', 11, len(text))
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC first')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.QUOTE_NOT_FOUND)

    def test_very_short_quote_matching_many_places_is_ambiguous(self):
        text = 'a a a'
        bound = bind_contextual_mentions(
            text, [Chunk('c1', 0, len(text))], 'c1',
            [ModelMention('a', 'Concept', 0.9, 'a')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.AMBIGUOUS)
        self.assertEqual(len(bound[0].quote_candidate_spans), 3)

    def test_overlapping_quotes_are_evaluated_independently(self):
        text = 'RPC first; RPC second.'
        chunk = Chunk('c1', 0, len(text))
        bound = bind_contextual_mentions(
            text, [chunk], 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC first; RPC'),
             ModelMention('RPC', 'Concept', 0.9, 'RPC second')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.AMBIGUOUS)
        self.assertEqual(bound[1].evidence_status, EvidenceStatus.RESOLVED)


class RepeatedQuoteAcrossChunksTest(unittest.TestCase):
    def test_same_quote_resolves_locally_in_each_chunk(self):
        text = 'RPC first. RPC second.'
        chunks = [Chunk('c1', 0, 10), Chunk('c2', 10, len(text))]
        first = bind_contextual_mentions(
            text, chunks, 'c1',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC first.')])
        second = bind_contextual_mentions(
            text, chunks, 'c2',
            [ModelMention('RPC', 'Concept', 0.9, 'RPC second.')])
        self.assertEqual(first[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((first[0].canonical_start, first[0].canonical_end), (0, 3))
        self.assertEqual(second[0].evidence_status, EvidenceStatus.RESOLVED)
        self.assertEqual((second[0].canonical_start, second[0].canonical_end), (11, 14))
