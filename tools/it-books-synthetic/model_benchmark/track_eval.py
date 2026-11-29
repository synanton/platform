#!/usr/bin/env python3
"""Occurrence-level evaluation for structural and metadata tracks.

Lexical evaluation remains in v6a_eval.LexicalEvaluator so existing scoring
semantics are preserved. This module applies the same evidence and duplicate
rules to structural/metadata occurrences without V6-A chunk assumptions.
"""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from v6a_eval import (  # noqa: E402
    AnnotationStatus, CandidateCategory, CandidateFinding, EvaluationMode,
    Occurrence, Outcome, TrackResult, evidence_valid,
)


class OccurrenceTrackEvaluator:
    def evaluate(self, track: str, gold: list[Occurrence], candidates: list,
                 canonical: str, expected_source_version: str | None,
                 inventory: list[Occurrence] | None = None,
                 mode: EvaluationMode = EvaluationMode.SELECTED_OCCURRENCE) -> TrackResult:
        track_key = track.lower()
        findings = []
        valid_candidates = []
        out_of_scope = 0
        for candidate in candidates:
            valid, reason = evidence_valid(candidate, canonical, expected_source_version)
            if not valid:
                findings.append(CandidateFinding(candidate, CandidateCategory.EVIDENCE_INVALID,
                                                 reason=reason))
                continue
            valid_candidates.append(candidate)

        seen = set()
        unique_candidates = []
        for candidate in valid_candidates:
            key = (candidate.surface.casefold(), candidate.proposed_type,
                   candidate.document_span.start, candidate.document_span.end)
            if key in seen:
                findings.append(CandidateFinding(candidate, CandidateCategory.DUPLICATE,
                                                 reason='same surface/type/span emitted more than once'))
            else:
                seen.add(key)
                unique_candidates.append(candidate)
        valid_candidates = unique_candidates

        used_candidates = set()
        exact_ok = 0
        exact_wrong_type = 0
        overlap_only = 0
        for occurrence in gold:
            exact = [c for c in valid_candidates
                     if id(c) not in used_candidates and c.document_span == occurrence.span]
            if exact:
                candidate = sorted(exact, key=lambda c: (
                    c.surface.casefold() != occurrence.surface.casefold(), c.candidate_id))[0]
                used_candidates.add(id(candidate))
                if candidate.surface.casefold() == occurrence.surface.casefold() and \
                        candidate.proposed_type == occurrence.semantic_type:
                    exact_ok += 1
                    findings.append(CandidateFinding(candidate, CandidateCategory.EXACT_MATCH,
                                                     matched_occurrence_id=occurrence.occurrence_id))
                else:
                    exact_wrong_type += 1
                    findings.append(CandidateFinding(
                        candidate, CandidateCategory.EXACT_SPAN_WRONG_TYPE,
                        matched_occurrence_id=occurrence.occurrence_id,
                        reason='exact span but incorrect surface/type'))
            else:
                overlaps = [c for c in valid_candidates
                            if id(c) not in used_candidates and c.document_span.overlaps(occurrence.span)]
                if overlaps:
                    candidate = sorted(overlaps, key=lambda c: c.candidate_id)[0]
                    used_candidates.add(id(candidate))
                    overlap_only += 1
                    findings.append(CandidateFinding(
                        candidate, CandidateCategory.OVERLAP_ONLY,
                        matched_occurrence_id=occurrence.occurrence_id,
                        reason='intersects gold span but not exact'))

        inventory_index = {(o.span.start, o.span.end, o.producer_track): o
                           for o in (inventory or [])}
        valid_unannotated = invalid = ambiguous = unclassified = 0
        for candidate in valid_candidates:
            if id(candidate) in used_candidates:
                continue
            key = (candidate.document_span.start, candidate.document_span.end, track_key)
            occurrence = inventory_index.get(key) if inventory is not None else None
            if occurrence is None:
                category = CandidateCategory.UNCLASSIFIED if inventory is None \
                    else CandidateCategory.AMBIGUOUS
                if category is CandidateCategory.UNCLASSIFIED:
                    unclassified += 1
                else:
                    ambiguous += 1
            elif occurrence.annotation_status is AnnotationStatus.POSITIVE:
                if candidate.surface.casefold() != occurrence.surface.casefold() or \
                        candidate.proposed_type != occurrence.semantic_type:
                    category = CandidateCategory.EXACT_SPAN_WRONG_TYPE
                    exact_wrong_type += 1
                else:
                    category = CandidateCategory.VALID_UNANNOTATED
                    valid_unannotated += 1
            elif occurrence.annotation_status is AnnotationStatus.NEGATIVE:
                category = CandidateCategory.INVALID_CANDIDATE
                invalid += 1
            elif occurrence.annotation_status is AnnotationStatus.OUT_OF_SCOPE:
                category = CandidateCategory.OUT_OF_SCOPE
                out_of_scope += 1
            else:
                category = CandidateCategory.AMBIGUOUS
                ambiguous += 1
            findings.append(CandidateFinding(
                candidate, category,
                matched_occurrence_id=None if occurrence is None else occurrence.occurrence_id))

        evidence_invalid = sum(1 for f in findings
                               if f.category is CandidateCategory.EVIDENCE_INVALID)
        duplicate = sum(1 for f in findings if f.category is CandidateCategory.DUPLICATE)
        gold_count = len(gold)
        metrics = {
            'mode': mode.value,
            'goldOccurrences': gold_count,
            'candidatesAfterScope': len(valid_candidates),
            'exactSpanMatches': exact_ok + exact_wrong_type,
            'exactSpanTypeMatches': exact_ok,
            'exactSpanWrongType': exact_wrong_type,
            'overlapOnly': overlap_only,
            'validUnannotated': valid_unannotated,
            'invalidCandidates': invalid,
            'duplicates': duplicate,
            'ambiguous': ambiguous,
            'outOfScope': out_of_scope,
            'evidenceInvalid': evidence_invalid,
            'unclassified': unclassified,
            'exactSpanRecall': (exact_ok + exact_wrong_type) / gold_count if gold_count else 0.0,
            'exactSpanTypeRecall': exact_ok / gold_count if gold_count else 0.0,
            'typeAccuracyOnExactSpan': exact_ok / (exact_ok + exact_wrong_type)
            if (exact_ok + exact_wrong_type) else 0.0,
            'precision': None,
            'recall': exact_ok / gold_count if gold_count else 0.0,
        }
        passed = exact_ok == gold_count and exact_wrong_type == 0 and \
            evidence_invalid == 0 and duplicate == 0
        return TrackResult(track_key, Outcome.PASS if passed else Outcome.FAIL,
                           metrics, findings)
