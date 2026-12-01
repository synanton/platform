import unittest

from surface_policy import (
    find_overlapping_positive, is_full_token_span, validate_exact_surface,
)


def occurrence(oid, surface, start, end, status='POSITIVE'):
    return {'occurrenceId': oid, 'surface': surface, 'producerTrack': 'LEXICAL',
            'annotationStatus': status, 'span': {'start': start, 'end': end}}


class SurfacePolicyTest(unittest.TestCase):
    def test_boundary_semantics_for_punctuation_markdown_hyphen_and_unicode(self):
        text = '(RPC) **Raft** node-a café'
        self.assertTrue(is_full_token_span(text, 1, 4))
        self.assertTrue(is_full_token_span(text, text.index('Raft'), text.index('Raft') + 4))
        self.assertTrue(is_full_token_span(text, text.index('node'), text.index('node') + 4))
        cafe = text.index('café')
        self.assertEqual(validate_exact_surface(text, cafe, cafe + 4, 'café'), [])
        self.assertIn('canonical slice does not equal exact surface',
                      validate_exact_surface(text, cafe, cafe + 4, 'cafe'))

    def test_plural_and_singular_are_distinct_exact_surfaces(self):
        text = 'Several nodes run.'
        self.assertEqual(validate_exact_surface(text, 8, 13, 'nodes'), [])
        self.assertIn('surface span is not a full source token',
                      validate_exact_surface(text, 8, 12, 'node'))
        self.assertFalse(is_full_token_span(text, 8, 12))

    def test_inflected_forms_are_not_silently_normalized(self):
        text = 'One message, several messages.'
        self.assertEqual(validate_exact_surface(text, 4, 11, 'message'), [])
        plural = text.index('messages')
        self.assertIn('surface span is not a full source token',
                      validate_exact_surface(text, plural, plural + len('message'), 'message'))
        self.assertEqual(validate_exact_surface(text, plural, plural + len('messages'),
                                                'messages'), [])

    def test_repeated_occurrences_are_independently_valid(self):
        text = 'node one; node two.'
        first, second = text.index('node'), text.index('node', 1)
        self.assertEqual(validate_exact_surface(text, first, first + 4, 'node'), [])
        self.assertEqual(validate_exact_surface(text, second, second + 4, 'node'), [])

    def test_combined_expression_one_positive_and_later_term_separate(self):
        text = 'Remote Procedure Call (RPC) is used. A later RPC is separate.'
        combined = occurrence('combined', 'Remote Procedure Call (RPC)', 0, 27)
        embedded = occurrence('embedded', 'RPC', 23, 26)
        later = occurrence('later', 'RPC', 45, 48)
        self.assertEqual(find_overlapping_positive([combined, embedded, later]),
                         [('combined', 'embedded')])

    def test_heading_and_body_occurrences_are_independent(self):
        text = '2.2 Raft\n**Raft** is an algorithm.'
        heading_start = text.index('2.2 Raft') + 4
        body_start = text.index('**Raft**') + 2
        heading = occurrence('heading', 'Raft', heading_start, heading_start + 4)
        body = occurrence('body', 'Raft', body_start, body_start + 4)
        self.assertEqual(find_overlapping_positive([heading, body]), [])


if __name__ == '__main__':
    unittest.main()
