import json, sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from v6a_eval import (
    AnnotationStatus, Candidate, EvaluationMode, LexicalEvaluator, Occurrence, Outcome,
    Span, evaluate_run,
)

ROOT = Path(__file__).resolve().parents[2]
RUN = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/results/run-v6a3'
GOLD = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json'
CANONICAL = ROOT / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'


def evidence():
    return {'sourceVersionId': 'v1', 'extractionGeneration': 'g1', 'projectionDigest': 'sha256:x'}


def candidate(surface, start, end, proposed_type='Concept', evidence_data=None, candidate_id=None):
    return Candidate(
        candidate_id=candidate_id or f'{surface}:{start}:{end}',
        surface=surface,
        proposed_type=proposed_type,
        document_span=Span(start, end),
        evidence=evidence_data if evidence_data is not None else evidence(),
    )


def gold_with(*mentions):
    return {'mentions': list(mentions)}


def gold_mention(identity, surface, start, end, semantic_type='Concept'):
    return {'id': identity, 'surface': surface, 'type': semantic_type,
            'span': {'start': start, 'end': end}}


class LayeredEvaluatorRegressionTest(unittest.TestCase):
    def test_v6a3_corrected_counts_and_track_outcomes(self):
        result = evaluate_run(RUN, GOLD, CANONICAL)
        tracks = result.tracks
        self.assertEqual(result.overall, Outcome.FAIL)
        self.assertEqual(tracks['structural'].outcome, Outcome.PASS)
        self.assertEqual(tracks['metadata'].outcome, Outcome.FAIL)
        self.assertEqual(tracks['lexical'].outcome, Outcome.FAIL)
        self.assertEqual(tracks['provenance'].outcome, Outcome.PASS)
        self.assertEqual(tracks['crossTrack'].outcome, Outcome.FAIL)

        lexical = tracks['lexical'].metrics
        self.assertEqual(lexical['goldLexicalOccurrences'], 11)
        self.assertEqual(lexical['exactSpanMatches'], 3)
        self.assertEqual(lexical['exactSpanTypeMatches'], 2)
        self.assertEqual(lexical['exactSpanWrongType'], 1)
        self.assertEqual(lexical['overlapOnly'], 1)
        self.assertEqual(lexical['evidenceInvalid'], 15)
        self.assertEqual(lexical['unclassified'], 59)
        self.assertEqual(lexical['invalidCandidates'], 0)

        metadata = tracks['metadata'].metrics
        self.assertTrue(metadata['authorValueMatches'])
        self.assertEqual(metadata['metadataLabelLeakageCount'], 7)

        provenance = tracks['provenance'].metrics
        self.assertEqual(provenance['provider'], 'regex')
        self.assertEqual(provenance['promptVersion'], 'NOT_APPLICABLE')
        self.assertEqual(provenance['schemaDigest'], 'NOT_APPLICABLE')


class LexicalEvaluatorMatchingTest(unittest.TestCase):
    CANONICAL = 'alpha beta gamma'
    GOLD = gold_with(gold_mention('gold:alpha', 'alpha', 0, 5))

    def evaluate(self, candidates, inventory=None, mode=EvaluationMode.SELECTED_OCCURRENCE,
                 metadata_labels=None):
        return LexicalEvaluator().evaluate(
            self.GOLD, candidates, self.CANONICAL, 'v1', inventory, mode,
            metadata_labels or set())

    def test_exact_span_and_type_passes_selected_mode(self):
        result = self.evaluate([candidate('alpha', 0, 5)])
        self.assertEqual(result.outcome, Outcome.PASS)
        self.assertEqual(result.metrics['exactSpanMatches'], 1)
        self.assertEqual(result.metrics['exactSpanTypeMatches'], 1)

    def test_exact_span_wrong_type_fails(self):
        result = self.evaluate([candidate('alpha', 0, 5, 'Algorithm')])
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['exactSpanWrongType'], 1)
        self.assertEqual(result.metrics['exactSpanTypeMatches'], 0)

    def test_overlap_is_diagnostic_not_exact(self):
        result = self.evaluate([candidate('alpha beta', 0, 10)])
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['exactSpanMatches'], 0)
        self.assertEqual(result.metrics['overlapOnly'], 1)

    def test_selected_mode_does_not_count_unclassified_as_false_positive(self):
        result = self.evaluate([candidate('alpha', 0, 5), candidate('beta', 6, 10)])
        self.assertEqual(result.outcome, Outcome.PASS)
        self.assertEqual(result.metrics['unclassified'], 1)
        self.assertEqual(result.metrics['invalidCandidates'], 0)

    def test_exhaustive_mode_uses_inventory_positives(self):
        inventory = [
            Occurrence('occ:alpha', 'alpha', 'Concept', Span(0, 5), AnnotationStatus.POSITIVE),
            Occurrence('occ:beta', 'beta', 'Concept', Span(6, 10), AnnotationStatus.POSITIVE),
        ]
        result = self.evaluate([candidate('alpha', 0, 5), candidate('beta', 6, 10)],
                               inventory, EvaluationMode.EXHAUSTIVE_OCCURRENCE)
        self.assertEqual(result.outcome, Outcome.PASS)
        self.assertEqual(result.metrics['validUnannotated'], 1)
        self.assertEqual(result.metrics['precision'], 1.0)
        self.assertEqual(result.metrics['recall'], 1.0)

    def test_exhaustive_mode_marks_inventory_negative_as_false_positive(self):
        inventory = [
            Occurrence('occ:alpha', 'alpha', 'Concept', Span(0, 5), AnnotationStatus.POSITIVE),
            Occurrence('occ:beta', 'beta', 'Concept', Span(6, 10), AnnotationStatus.NEGATIVE),
        ]
        result = self.evaluate([candidate('alpha', 0, 5), candidate('beta', 6, 10)],
                               inventory, EvaluationMode.EXHAUSTIVE_OCCURRENCE)
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['invalidCandidates'], 1)
        self.assertEqual(result.metrics['precision'], 0.5)

    def test_exhaustive_mode_requires_inventory(self):
        result = self.evaluate([candidate('alpha', 0, 5)], None,
                               EvaluationMode.EXHAUSTIVE_OCCURRENCE)
        self.assertEqual(result.outcome, Outcome.BLOCKED)

    def test_duplicate_candidate_is_detected(self):
        result = self.evaluate([candidate('alpha', 0, 5, candidate_id='a'),
                                candidate('alpha', 0, 5, candidate_id='b')])
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['duplicates'], 1)

    def test_metadata_label_is_out_of_scope_for_lexical_track(self):
        result = self.evaluate([candidate('alpha', 0, 5)],
                               metadata_labels={'alpha'})
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['outOfScope'], 1)

    def test_evidence_invalid_is_not_a_semantic_success(self):
        bad = candidate('alpha', 0, 5, evidence_data={
            'sourceVersionId': '', 'extractionGeneration': 'g1', 'projectionDigest': 'sha256:x'})
        result = self.evaluate([bad])
        self.assertEqual(result.outcome, Outcome.FAIL)
        self.assertEqual(result.metrics['evidenceInvalid'], 1)
        self.assertEqual(result.metrics['exactSpanMatches'], 0)


if __name__ == '__main__':
    unittest.main()
