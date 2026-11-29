import inspect, sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from occurrence_identity import is_valid_occurrence_id, occurrence_id

BASE = dict(
    source_document_id='synthetic-distributed-systems-primer-v1',
    source_format='markdown',
    source_digest='c' * 64,
    source_version='6937e6eb-0f26-570d-aed0-76b37c91cde1',
    canonical_digest='sha256:' + 'a' * 64,
    producer_track='LEXICAL',
    start=1222,
    end=1225,
    surface='RPC',
)


class OccurrenceIdentityTest(unittest.TestCase):
    def test_valid_identity(self):
        value = occurrence_id(**BASE)
        self.assertRegex(value, r'^gold2:occ:[0-9a-f]{64}$')
        self.assertTrue(is_valid_occurrence_id(value))

    def test_rejects_malformed_ids(self):
        for value in ['occ:rpc:1222', 'gold2:occ:' + 'A' * 64,
                      'gold2:occ:' + 'a' * 63, 'gold2:occ:', '']:
            self.assertFalse(is_valid_occurrence_id(value), value)

    def test_repeated_occurrence_different_span_has_different_id(self):
        self.assertNotEqual(occurrence_id(**BASE), occurrence_id(**dict(BASE, start=1489, end=1498)))

    def test_identity_does_not_accept_model_or_provider_inputs(self):
        parameters = inspect.signature(occurrence_id).parameters
        for forbidden in ['model_id', 'provider_id', 'annotation_generation', 'review_status']:
            self.assertNotIn(forbidden, parameters)


if __name__ == '__main__':
    unittest.main()
