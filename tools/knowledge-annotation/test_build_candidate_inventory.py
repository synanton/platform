import sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from build_candidate_inventory import build_inventory
from validate_gold_v2 import validate_dataset

CANONICAL = 'RPC appears here. RPC appears again.\n'
GOLD = {
    'fixture': {
        'documentId': 'doc', 'fixtureVersion': 'v1',
        'sourceSha256': 'a' * 64, 'sourcePath': 'doc.md',
        'mediaType': 'text/markdown',
    },
    'ontology': {
        'ontologyId': 'it-books', 'releaseId': 'release',
        'releaseDigest': 'b' * 64,
    },
    'mentions': [
        {'id': 'gold:rpc', 'surface': 'RPC', 'type': 'Concept'},
    ],
}


class CandidateInventoryBuilderTest(unittest.TestCase):
    def test_enumerates_all_occurrences_and_validates(self):
        dataset = build_inventory(CANONICAL, GOLD, 'markdown', 'p1-structural-text',
                                  'synanton.p1-structural-text', '1', 'test scope')
        self.assertEqual(len(dataset['occurrences']), 2)
        ids = {o['occurrenceId'] for o in dataset['occurrences']}
        self.assertEqual(len(ids), 2)
        self.assertEqual(validate_dataset(dataset)['occurrenceCount'], 2)

    def test_is_deterministic(self):
        first = build_inventory(CANONICAL, GOLD, 'markdown', 'p1-structural-text',
                                'synanton.p1-structural-text', '1', 'test scope')
        second = build_inventory(CANONICAL, GOLD, 'markdown', 'p1-structural-text',
                                 'synanton.p1-structural-text', '1', 'test scope')
        self.assertEqual(first, second)
        self.assertEqual(first['datasetDigest'], second['datasetDigest'])


if __name__ == '__main__':
    unittest.main()
