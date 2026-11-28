import inspect, sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from v6b_identity import is_valid_mention_id, mention_id

BASE = dict(
    tenant_id='synthetic-ingestion',
    document_id='synthetic-distributed-systems-primer-v1',
    version_id='6937e6eb-0f26-570d-aed0-76b37c91cde1',
    source_digest='sha256:' + 'd' * 64,
    projection_digest='sha256:' + '5' * 64,
    producer_track='LEXICAL',
    start=1222,
    end=1225,
    surface='RPC',
)


class V6BIdentityTest(unittest.TestCase):
    def test_valid_formula(self):
        value = mention_id(**BASE)
        self.assertRegex(value, r'^v6b:mention:[0-9a-f]{64}$')
        self.assertTrue(is_valid_mention_id(value))

    def test_rejects_legacy_or_malformed_ids(self):
        for value in [
            'mention:gold:concept:rpc',
            'mention:surface:node',
            'v6b:mention:' + 'A' * 64,
            'v6b:mention:' + 'a' * 63,
            'v6b:mention:' + 'g' * 64,
            'v6b:mention:',
            '',
        ]:
            self.assertFalse(is_valid_mention_id(value), value)

    def test_same_occurrence_is_deterministic(self):
        self.assertEqual(mention_id(**BASE), mention_id(**BASE))

    def test_same_surface_different_offsets_produces_different_ids(self):
        other = dict(BASE, start=1489, end=1498)
        self.assertNotEqual(mention_id(**BASE), mention_id(**other))

    def test_semantic_type_and_provider_are_not_identity_inputs(self):
        parameters = inspect.signature(mention_id).parameters
        self.assertNotIn('semantic_type', parameters)
        self.assertNotIn('provider_id', parameters)
        self.assertNotIn('provider_uuid', parameters)


if __name__ == '__main__':
    unittest.main()
