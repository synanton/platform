"""Deterministic prompt-v2 contract tests. These do not call a model."""
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_contextual_mentions


def bind(text, mentions):
    return bind_contextual_mentions(text, [Chunk('c1', 0, len(text))], 'c1', mentions)


def full_token(canonical, start, end):
    left = canonical[start - 1] if start > 0 else ' '
    right = canonical[end] if end < len(canonical) else ' '
    return not (left.isalnum() or left == '_') and not (right.isalnum() or right == '_')


class ExactSurfaceBoundaryTest(unittest.TestCase):
    def test_plural_surface_is_not_substituted_with_singular(self):
        text = 'Several nodes run. A node sends.'
        good = bind(text, [ModelMention('nodes', 'Concept', 0.9, 'Several nodes run.'),
                           ModelMention('node', 'Concept', 0.9, 'A node sends.')])
        self.assertEqual([m.evidence_status for m in good],
                         [EvidenceStatus.RESOLVED, EvidenceStatus.RESOLVED])
        self.assertEqual((good[0].canonical_start, good[0].canonical_end), (8, 13))
        self.assertEqual((good[1].canonical_start, good[1].canonical_end), (21, 25))

    def test_binder_alone_cannot_enforce_full_word_boundary(self):
        text = 'Several nodes run.'
        bound = bind(text, [ModelMention('node', 'Concept', 0.9, 'Several nodes run.')])
        self.assertEqual(bound[0].evidence_status, EvidenceStatus.RESOLVED)
        start, end = bound[0].canonical_start, bound[0].canonical_end
        self.assertEqual(text[start:end], 'node')
        self.assertFalse(full_token(text, start, end))

    def test_plural_surface_is_a_full_token(self):
        text = 'Several nodes run.'
        bound = bind(text, [ModelMention('nodes', 'Concept', 0.9, 'Several nodes run.')])
        start, end = bound[0].canonical_start, bound[0].canonical_end
        self.assertTrue(full_token(text, start, end))


class HeadingDefinitionBodyTest(unittest.TestCase):
    def test_heading_definition_and_later_body_are_all_occurrences(self):
        text = '2.2 Raft\n**Raft** is an algorithm. In the Raft example.'
        headings = [(text.index('2.2 Raft') + 4, text.index('2.2 Raft') + 8),
                    (text.index('**Raft**') + 2, text.index('**Raft**') + 6),
                    (text.index('In the Raft') + 7, text.index('In the Raft') + 11)]
        bound = bind(text, [
            ModelMention('Raft', 'Algorithm', 0.9, '2.2 Raft'),
            ModelMention('Raft', 'Algorithm', 0.9, '**Raft** is an algorithm.'),
            ModelMention('Raft', 'Algorithm', 0.9, 'In the Raft example.'),
        ])
        self.assertEqual([m.evidence_status for m in bound],
                         [EvidenceStatus.RESOLVED] * 3)
        self.assertEqual(sorted((m.canonical_start, m.canonical_end) for m in bound),
                         sorted(headings))


class CombinedExpressionTest(unittest.TestCase):
    def test_combined_expression_is_one_occurrence_and_later_rpc_is_separate(self):
        text = 'Remote Procedure Call (RPC) is used. A later RPC is separate.'
        bound = bind(text, [
            ModelMention('Remote Procedure Call (RPC)', 'Concept', 0.9,
                         'Remote Procedure Call (RPC) is used.'),
            ModelMention('RPC', 'Concept', 0.9, 'A later RPC is separate.'),
        ])
        self.assertEqual([m.evidence_status for m in bound],
                         [EvidenceStatus.RESOLVED, EvidenceStatus.RESOLVED])
        self.assertEqual((bound[0].canonical_start, bound[0].canonical_end), (0, 27))
        self.assertEqual((bound[1].canonical_start, bound[1].canonical_end), (45, 48))


class TypeDisciplineTest(unittest.TestCase):
    def test_algorithm_vs_concept_contract(self):
        text = 'Raft uses leader election and log replication. A node sends a message.'
        expected = {
            'Raft': 'Algorithm',
            'leader election': 'Algorithm',
            'log replication': 'Algorithm',
            'node': 'Concept',
            'message': 'Concept',
        }
        mentions = [ModelMention(surface, typ, 0.9, text) for surface, typ in expected.items()]
        bound = bind(text, mentions)
        self.assertEqual([m.evidence_status for m in bound],
                         [EvidenceStatus.RESOLVED] * len(mentions))
        self.assertEqual([m.type for m in bound], list(expected.values()))
        wrong = bind(text, [ModelMention('leader election', 'Concept', 0.9,
                                        'leader election')])
        self.assertNotEqual(wrong[0].type, 'Algorithm')


if __name__ == '__main__':
    unittest.main()
