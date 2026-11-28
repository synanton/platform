#!/usr/bin/env python3
"""Layered V6-A evaluator: structural, metadata, lexical, provenance, cross-track.

This module is evaluation-only. It never changes extraction code, frozen gold,
the source fixture, or historical run artifacts.
"""
from __future__ import annotations

import argparse
import csv
import difflib
import json
import re
from dataclasses import dataclass, field
from enum import Enum
from pathlib import Path
from typing import Iterable, Optional


class Outcome(str, Enum):
    PASS = 'PASS'
    FAIL = 'FAIL'
    BLOCKED = 'BLOCKED'
    NOT_EVALUATED = 'NOT_EVALUATED'


class EvaluationMode(str, Enum):
    SELECTED_OCCURRENCE = 'SELECTED_OCCURRENCE'
    EXHAUSTIVE_OCCURRENCE = 'EXHAUSTIVE_OCCURRENCE'


class AnnotationStatus(str, Enum):
    POSITIVE = 'POSITIVE'
    NEGATIVE = 'NEGATIVE'
    AMBIGUOUS = 'AMBIGUOUS'
    OUT_OF_SCOPE = 'OUT_OF_SCOPE'


class CandidateCategory(str, Enum):
    EXACT_MATCH = 'EXACT_MATCH'
    EXACT_SPAN_WRONG_TYPE = 'EXACT_SPAN_WRONG_TYPE'
    OVERLAP_ONLY = 'OVERLAP_ONLY'
    VALID_UNANNOTATED = 'VALID_UNANNOTATED'
    INVALID_CANDIDATE = 'INVALID_CANDIDATE'
    DUPLICATE = 'DUPLICATE'
    AMBIGUOUS = 'AMBIGUOUS'
    OUT_OF_SCOPE = 'OUT_OF_SCOPE'
    EVIDENCE_INVALID = 'EVIDENCE_INVALID'
    UNCLASSIFIED = 'UNCLASSIFIED'


@dataclass(frozen=True)
class Span:
    start: int
    end: int

    def overlaps(self, other: 'Span') -> bool:
        return not (self.end <= other.start or self.start >= other.end)


@dataclass(frozen=True)
class Occurrence:
    occurrence_id: str
    surface: str
    semantic_type: str
    span: Span
    annotation_status: AnnotationStatus = AnnotationStatus.POSITIVE
    producer_track: str = 'lexical'
    context: str = ''


@dataclass
class Candidate:
    candidate_id: str
    surface: str
    proposed_type: str
    producer_track: str = 'lexical'
    chunk_ordinal: Optional[int] = None
    section_path: str = ''
    char_start: Optional[int] = None
    char_end: Optional[int] = None
    document_span: Optional[Span] = None
    evidence: dict = field(default_factory=dict)


@dataclass
class CandidateFinding:
    candidate: Candidate
    category: CandidateCategory
    matched_occurrence_id: Optional[str] = None
    reason: str = ''


@dataclass
class TrackResult:
    track: str
    outcome: Outcome
    metrics: dict
    findings: list = field(default_factory=list)
    notes: list = field(default_factory=list)

    def to_dict(self):
        return {
            'track': self.track,
            'outcome': self.outcome.value,
            'metrics': self.metrics,
            'findings': [
                {
                    'candidate_id': f.candidate.candidate_id,
                    'surface': f.candidate.surface,
                    'proposed_type': f.candidate.proposed_type,
                    'category': f.category.value,
                    'matched_occurrence_id': f.matched_occurrence_id,
                    'span': None if f.candidate.document_span is None else [
                        f.candidate.document_span.start, f.candidate.document_span.end],
                    'reason': f.reason,
                }
                for f in self.findings
            ],
            'notes': self.notes,
        }


@dataclass
class EvaluationResult:
    run_id: str
    mode: str
    tracks: dict
    overall: Outcome
    notes: list = field(default_factory=list)

    def to_dict(self):
        return {
            'runId': self.run_id,
            'mode': self.mode,
            'overall': self.overall.value,
            'tracks': {name: track.to_dict() for name, track in self.tracks.items()},
            'notes': self.notes,
        }


def _json_rows(path: Path) -> list[dict]:
    rows = []
    for line in path.read_text().splitlines():
        line = line.strip()
        if line.startswith('{'):
            rows.append(json.loads(line.replace('\\\\"', '\\"')))
    return rows


def load_chunks(run_dir: Path) -> list[dict]:
    return _json_rows(run_dir / 'raw/chunks-json.txt')


def load_extraction_rows(run_dir: Path) -> list[dict]:
    return _json_rows(run_dir / 'raw/extraction-results-json.txt')


def load_run_evidence(run_dir: Path) -> dict:
    path = run_dir / 'extraction-evidence.json'
    return json.loads(path.read_text()) if path.exists() else {}


def load_run_manifest(run_dir: Path) -> dict:
    path = run_dir / 'run-manifest.json'
    return json.loads(path.read_text()) if path.exists() else {}


def load_processing_metadata(run_dir: Path) -> dict:
    path = run_dir / 'raw/processing-runs-json.txt'
    if not path.exists():
        return {}
    rows = _json_rows(path)
    if not rows:
        return {}
    input_json = json.loads(rows[0].get('input_json') or '{}')
    return input_json.get('extraction_metadata') or {}


def load_gold(path: Path) -> dict:
    return json.loads(path.read_text())


def _chunk_mapping(chunk: dict, canonical: str):
    start = chunk['document_offset_start']
    canonical_slice = canonical[start:chunk['document_offset_end']]
    chunk_text = chunk['chunk_text'].replace('\\n', '\n')
    matcher = difflib.SequenceMatcher(None, chunk_text, canonical_slice, autojunk=False)
    mapping = [None] * (len(chunk_text) + 1)
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == 'equal':
            for offset in range(i2 - i1):
                mapping[i1 + offset] = start + j1 + offset
            mapping[i2] = start + j2
    return mapping


def load_candidates(run_dir: Path, canonical: str) -> list[Candidate]:
    chunks = {c['chunk_ordinal']: c for c in load_chunks(run_dir)}
    mappings = {ordinal: _chunk_mapping(chunk, canonical) for ordinal, chunk in chunks.items()}
    evidence = load_run_evidence(run_dir)
    projection_digest = None
    projections = evidence.get('scep', {}).get('projections') or []
    if projections:
        projection_digest = projections[0].get('digest')
    candidates = []
    for row in load_extraction_rows(run_dir):
        chunk = chunks[row['chunk_ordinal']]
        mapping = mappings[row['chunk_ordinal']]
        for entity in json.loads(row['entities_json']):
            start = mapping[entity['charStart']] if entity['charStart'] < len(mapping) else None
            end = mapping[entity['charEnd']] if entity['charEnd'] < len(mapping) else None
            candidate = Candidate(
                candidate_id=f"{row['chunk_ordinal']}:{entity.get('mentionId', entity['charStart'])}",
                surface=entity['surfaceForm'],
                proposed_type=entity['proposedType'],
                chunk_ordinal=row['chunk_ordinal'],
                section_path=chunk['section_path'],
                char_start=entity['charStart'],
                char_end=entity['charEnd'],
                document_span=None if start is None or end is None else Span(start, end),
                evidence={
                    'chunkOrdinal': row['chunk_ordinal'],
                    'charStart': entity['charStart'],
                    'charEnd': entity['charEnd'],
                    'sourceVersionId': row.get('source_version_id'),
                    'extractionGeneration': row.get('extraction_generation'),
                    'projectionDigest': projection_digest,
                },
            )
            candidates.append(candidate)
    return candidates


def load_inventory(path: Path) -> list[Occurrence]:
    occurrences = []
    with path.open(newline='') as handle:
        for row in csv.DictReader(handle):
            occurrences.append(Occurrence(
                occurrence_id=row['occurrence_id'],
                surface=row['surface'],
                semantic_type=row['semantic_type'],
                span=Span(int(row['start_offset']), int(row['end_offset'])),
                annotation_status=AnnotationStatus(row['annotation_status']),
                producer_track=row.get('producer_track') or 'lexical',
                context=row.get('context') or '',
            ))
    return occurrences


def evidence_valid(candidate: Candidate, canonical: str, expected_source_version: Optional[str]) -> tuple[bool, str]:
    if candidate.document_span is None:
        return False, 'document span unavailable'
    span = candidate.document_span
    if span.start < 0 or span.end <= span.start or span.end > len(canonical):
        return False, 'canonical range out of bounds'
    if canonical[span.start:span.end] != candidate.surface:
        return False, 'surface does not match canonical slice'
    evidence = candidate.evidence
    if not evidence.get('sourceVersionId'):
        return False, 'source version missing'
    if expected_source_version and evidence['sourceVersionId'] != expected_source_version:
        return False, 'source version mismatch'
    if not evidence.get('extractionGeneration'):
        return False, 'extraction generation missing'
    if not evidence.get('projectionDigest'):
        return False, 'canonical projection digest missing'
    return True, ''


class StructuralEvaluator:
    def evaluate(self, gold: dict, chunks: list[dict]) -> TrackResult:
        gold_chunks = {c['sectionPath']: c for c in gold['chunks']}
        generated = {c['section_path']: c for c in chunks}
        missing = sorted(set(gold_chunks) - set(generated))
        unexpected = sorted(set(generated) - set(gold_chunks))
        level_mismatch = []
        parent_mismatch = []
        offset_mismatch = []
        for path in sorted(set(gold_chunks) & set(generated)):
            g = gold_chunks[path]
            c = generated[path]
            if c['heading_level'] != g['headingLevel']:
                level_mismatch.append(path)
            expected_parent = next((p for p in gold_chunks if p != path and path.startswith(p + ' > ')), None)
            if expected_parent and c.get('parent_section_path') and c['parent_section_path'] != expected_parent:
                parent_mismatch.append(path)
            if c['document_offset_start'] < 0 or c['document_offset_end'] <= c['document_offset_start']:
                offset_mismatch.append(path)
        metrics = {
            'goldChunks': len(gold_chunks), 'generatedChunks': len(generated),
            'matchedChunks': len(set(gold_chunks) & set(generated)),
            'missingChunks': missing, 'unexpectedChunks': unexpected,
            'headingLevelMismatches': level_mismatch, 'parentMismatches': parent_mismatch,
            'offsetMismatches': offset_mismatch,
        }
        passed = not missing and not unexpected and not level_mismatch and not offset_mismatch
        return TrackResult('structural', Outcome.PASS if passed else Outcome.FAIL, metrics,
                           notes=['Structural track uses SCEP hierarchy/chunk data, not lexical candidates.'])


class MetadataEvaluator:
    def __init__(self, metadata: dict, labels: Optional[set[str]] = None):
        self.metadata = metadata
        self.labels = labels or {'Author', 'Edition', 'Document ID', 'SPDX-License-Identifier',
                                 'Source', 'Version', 'CC0-1'}

    def evaluate(self, gold: dict, lexical_candidates: Iterable[Candidate]) -> TrackResult:
        author_gold = next((m['surface'] for m in gold['mentions'] if m['type'] == 'Author'), None)
        author_observed = self.metadata.get('Author')
        leakage = [c for c in lexical_candidates if c.surface in self.labels]
        metrics = {
            'authorExpected': author_gold,
            'authorObserved': author_observed,
            'authorValueMatches': author_gold == author_observed,
            'metadataLabelLeakageCount': len(leakage),
            'leakedLabels': sorted({c.surface for c in leakage}),
        }
        passed = metrics['authorValueMatches'] and not leakage
        return TrackResult('metadata', Outcome.PASS if passed else Outcome.FAIL, metrics,
                           notes=['Metadata labels may not be emitted by the lexical producer.'])


class LexicalEvaluator:
    def evaluate(self, gold: dict, candidates: list[Candidate], canonical: str,
                 expected_source_version: Optional[str],
                 inventory: Optional[list[Occurrence]] = None,
                 mode: EvaluationMode = EvaluationMode.SELECTED_OCCURRENCE,
                 metadata_labels: Optional[set[str]] = None) -> TrackResult:
        lexical_gold = [m for m in gold['mentions'] if m['type'] in {'Concept', 'Algorithm'}]
        gold_occurrences = [
            Occurrence(m['id'], m['surface'], m['type'], Span(m['span']['start'], m['span']['end']))
            for m in lexical_gold
        ]
        metadata_labels = metadata_labels or {'Author', 'Edition', 'Document ID',
                                              'SPDX-License-Identifier', 'Source', 'Version', 'CC0-1'}
        findings = []
        valid_candidates = []
        out_of_scope = 0
        for candidate in candidates:
            valid, reason = evidence_valid(candidate, canonical, expected_source_version)
            if not valid:
                findings.append(CandidateFinding(candidate, CandidateCategory.EVIDENCE_INVALID, reason=reason))
                continue
            if candidate.surface in metadata_labels:
                findings.append(CandidateFinding(candidate, CandidateCategory.OUT_OF_SCOPE,
                                                 reason='metadata label belongs to metadata track'))
                out_of_scope += 1
                continue
            valid_candidates.append(candidate)

        # Duplicate detection is independent of gold matching.
        seen = {}
        unique_candidates = []
        for candidate in valid_candidates:
            key = (candidate.surface.casefold(), candidate.proposed_type,
                   candidate.document_span.start, candidate.document_span.end)
            if key in seen:
                findings.append(CandidateFinding(candidate, CandidateCategory.DUPLICATE,
                                                 reason='same surface/type/span emitted more than once'))
            else:
                seen[key] = candidate
                unique_candidates.append(candidate)
        valid_candidates = unique_candidates

        used_candidates = set()
        exact_ok = 0
        exact_wrong_type = 0
        overlap_only = 0
        for occurrence in gold_occurrences:
            exact = [c for c in valid_candidates
                     if id(c) not in used_candidates and c.document_span == occurrence.span]
            if exact:
                candidate = sorted(exact, key=lambda c: (c.surface.casefold() != occurrence.surface.casefold(),
                                                          c.candidate_id))[0]
                used_candidates.add(id(candidate))
                if candidate.surface.casefold() == occurrence.surface.casefold() and \
                        candidate.proposed_type == occurrence.semantic_type:
                    exact_ok += 1
                    findings.append(CandidateFinding(candidate, CandidateCategory.EXACT_MATCH,
                                                     matched_occurrence_id=occurrence.occurrence_id))
                else:
                    exact_wrong_type += 1
                    findings.append(CandidateFinding(candidate, CandidateCategory.EXACT_SPAN_WRONG_TYPE,
                                                     matched_occurrence_id=occurrence.occurrence_id,
                                                     reason='exact span but incorrect surface/type'))
            else:
                overlaps = [c for c in valid_candidates
                            if id(c) not in used_candidates and c.document_span.overlaps(occurrence.span)]
                if overlaps:
                    candidate = sorted(overlaps, key=lambda c: c.candidate_id)[0]
                    used_candidates.add(id(candidate))
                    overlap_only += 1
                    findings.append(CandidateFinding(candidate, CandidateCategory.OVERLAP_ONLY,
                                                     matched_occurrence_id=occurrence.occurrence_id,
                                                     reason='intersects gold span but not exact'))

        inventory_index = {(o.span.start, o.span.end, o.producer_track): o for o in (inventory or [])}
        valid_unannotated = invalid = ambiguous = unclassified = 0
        for candidate in valid_candidates:
            if id(candidate) in used_candidates:
                continue
            key = (candidate.document_span.start, candidate.document_span.end, 'lexical')
            occurrence = inventory_index.get(key) if inventory is not None else None
            if occurrence is None:
                category = CandidateCategory.UNCLASSIFIED if inventory is None else CandidateCategory.AMBIGUOUS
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
                    category = CandidateCategory.VALID_UNANNOTATED; valid_unannotated += 1
            elif occurrence.annotation_status is AnnotationStatus.NEGATIVE:
                category = CandidateCategory.INVALID_CANDIDATE; invalid += 1
            elif occurrence.annotation_status is AnnotationStatus.OUT_OF_SCOPE:
                category = CandidateCategory.OUT_OF_SCOPE; out_of_scope += 1
            else:
                category = CandidateCategory.AMBIGUOUS; ambiguous += 1
            findings.append(CandidateFinding(candidate, category,
                                             matched_occurrence_id=None if occurrence is None else occurrence.occurrence_id))

        evidence_invalid = sum(1 for f in findings if f.category is CandidateCategory.EVIDENCE_INVALID)
        duplicate = sum(1 for f in findings if f.category is CandidateCategory.DUPLICATE)
        gold_count = len(gold_occurrences)
        metrics = {
            'mode': mode.value,
            'goldLexicalOccurrences': gold_count,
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
            'typeAccuracyOnExactSpan': exact_ok / (exact_ok + exact_wrong_type) if (exact_ok + exact_wrong_type) else 0.0,
        }
        if mode is EvaluationMode.SELECTED_OCCURRENCE:
            passed = exact_ok == gold_count and exact_wrong_type == 0 and evidence_invalid == 0 and duplicate == 0
            metrics['precision'] = None
            metrics['recall'] = metrics['exactSpanTypeRecall']
        else:
            if inventory is None:
                return TrackResult('lexical', Outcome.BLOCKED, metrics,
                                   findings, ['Exhaustive mode requires an occurrence inventory.'])
            in_scope_positives = [o for o in inventory if o.producer_track == 'lexical'
                                  and o.annotation_status is AnnotationStatus.POSITIVE]
            true_positive = exact_ok + valid_unannotated
            false_positive = invalid
            false_negative = max(0, len(in_scope_positives) - true_positive)
            precision = true_positive / (true_positive + false_positive) if (true_positive + false_positive) else 1.0
            recall = true_positive / len(in_scope_positives) if in_scope_positives else 1.0
            passed = precision == 1.0 and recall == 1.0 and ambiguous == 0 and out_of_scope == 0
            metrics.update({'precision': precision, 'recall': recall,
                            'inScopePositives': len(in_scope_positives),
                            'falsePositives': false_positive, 'falseNegatives': false_negative})
        return TrackResult('lexical', Outcome.PASS if passed else Outcome.FAIL, metrics, findings)


class ProvenanceEvaluator:
    def evaluate(self, provider: str, engine: Optional[str], configuration: dict,
                 source_version: Optional[str], extraction_generation: Optional[str],
                 prompt_version: Optional[str], schema_version: Optional[str],
                 schema_digest: Optional[str]) -> TrackResult:
        provider = (provider or '').lower()
        notes = []
        if provider == 'regex':
            prompt_state = 'NOT_APPLICABLE'
            schema_state = 'NOT_APPLICABLE'
            required = {
                'provider': bool(provider),
                'engine': bool(engine),
                'configuration': bool(configuration),
                'sourceVersion': bool(source_version),
                'extractionGeneration': bool(extraction_generation),
            }
        else:
            prompt_state = 'PRESENT' if prompt_version and prompt_version != 'unknown' else 'MISSING'
            schema_state = 'PRESENT' if schema_digest else 'MISSING'
            required = {
                'provider': bool(provider),
                'engine': bool(engine),
                'configuration': bool(configuration),
                'sourceVersion': bool(source_version),
                'extractionGeneration': bool(extraction_generation),
                'promptVersion': prompt_state == 'PRESENT',
                'schemaDigest': schema_state == 'PRESENT',
            }
            notes.append('LLM providers require prompt and schema identities.')
        metrics = {'provider': provider, 'engine': engine, 'promptVersion': prompt_state,
                   'schemaVersion': schema_version, 'schemaDigest': schema_state,
                   'requiredFields': required}
        passed = all(required.values())
        return TrackResult('provenance', Outcome.PASS if passed else Outcome.FAIL, metrics, notes=notes)


class CrossTrackEvaluator:
    def evaluate(self, gold: dict, candidates: list[Candidate],
                 metadata_labels: set[str], graph_enabled: bool,
                 accepted_relations: int = 0) -> TrackResult:
        structural_surfaces = {m['surface'] for m in gold['mentions']
                               if m['type'] in {'Book', 'Chapter', 'Section'}}
        metadata_leakage = [c for c in candidates if c.surface in metadata_labels]
        structural_leakage = [c for c in candidates if c.surface in structural_surfaces]
        duplicates = {}
        for candidate in candidates:
            if candidate.document_span is None:
                continue
            key = (candidate.surface.casefold(), candidate.proposed_type,
                   candidate.document_span.start, candidate.document_span.end)
            duplicates[key] = duplicates.get(key, 0) + 1
        duplicate_keys = {k: v for k, v in duplicates.items() if v > 1}
        metrics = {
            'metadataLabelLeakageCount': len(metadata_leakage),
            'structuralHeadingLeakageCount': len(structural_leakage),
            'duplicateCandidateGroups': len(duplicate_keys),
            'graphEnabled': graph_enabled,
            'acceptedRelations': accepted_relations,
        }
        passed = not metadata_leakage and not structural_leakage and not duplicate_keys \
            and not graph_enabled and accepted_relations == 0
        return TrackResult('crossTrack', Outcome.PASS if passed else Outcome.FAIL, metrics,
                           notes=['Cross-track checks forbid duplicate ownership and unauthorized downstream writes.'])


def evaluate_run(run_dir: Path, gold_path: Path, canonical_text_path: Path,
                 mode: EvaluationMode = EvaluationMode.SELECTED_OCCURRENCE,
                 inventory_path: Optional[Path] = None) -> EvaluationResult:
    canonical = canonical_text_path.read_text()
    gold = load_gold(gold_path)
    chunks = load_chunks(run_dir)
    candidates = load_candidates(run_dir, canonical)
    manifest = load_run_manifest(run_dir)
    evidence = load_run_evidence(run_dir)
    source_version = evidence.get('sourceVersionId') or \
        (evidence.get('scep', {}) or {}).get('sourceVersion')
    projection = (evidence.get('scep', {}).get('projections') or [{}])[0]
    provider = (manifest.get('pipeline', {}) or {}).get('extractionProvider', 'regex')
    engine = None
    log_path = run_dir / 'raw/synflux-extraction.log'
    if log_path.exists():
        match = re.search(r'engine=([A-Za-z0-9_]+)', log_path.read_text())
        engine = match.group(1) if match else None
    extraction_generation = next((c.evidence.get('extractionGeneration') for c in candidates
                                  if c.evidence.get('extractionGeneration')), None)
    prompt_version = None
    schema_version = None
    schema_digest = None
    rows = load_extraction_rows(run_dir)
    if rows:
        prompt_version = rows[0].get('prompt_version')
        schema_version = rows[0].get('schema_version')
        schema_digest = rows[0].get('schema_digest')
    metadata = evidence.get('scep', {}).get('descriptor', {}) if evidence else {}
    # The run manifest/evidence may not carry SCEP metadata directly; use extraction evidence.
    extraction_metadata = load_processing_metadata(run_dir)
    inventory = load_inventory(inventory_path) if inventory_path else None
    metadata_labels = {'Author', 'Edition', 'Document ID', 'SPDX-License-Identifier',
                       'Source', 'Version', 'CC0-1'}

    structural = StructuralEvaluator().evaluate(gold, chunks)
    metadata_track = MetadataEvaluator(extraction_metadata, metadata_labels).evaluate(gold, candidates)
    lexical = LexicalEvaluator().evaluate(gold, candidates, canonical, source_version,
                                          inventory, mode, metadata_labels)
    provenance = ProvenanceEvaluator().evaluate(
        provider, engine, manifest.get('pipeline', {}), source_version, extraction_generation,
        prompt_version, schema_version, schema_digest)
    graph_enabled = bool((manifest.get('pipeline', {}) or {}).get('graphEnabled', False))
    cross = CrossTrackEvaluator().evaluate(gold, candidates, metadata_labels, graph_enabled, 0)
    tracks = {'structural': structural, 'metadata': metadata_track, 'lexical': lexical,
              'provenance': provenance, 'crossTrack': cross}
    overall = Outcome.PASS if all(t.outcome is Outcome.PASS for t in tracks.values()) else Outcome.FAIL
    return EvaluationResult(manifest.get('runId', run_dir.name), mode.value, tracks, overall)


def main(argv=None):
    parser = argparse.ArgumentParser(description='Layered V6-A evaluator')
    parser.add_argument('--run-dir', type=Path, required=True)
    parser.add_argument('--gold', type=Path, required=True)
    parser.add_argument('--canonical-text', type=Path, required=True)
    parser.add_argument('--mode', choices=[m.value for m in EvaluationMode],
                        default=EvaluationMode.SELECTED_OCCURRENCE.value)
    parser.add_argument('--inventory', type=Path)
    parser.add_argument('--out', type=Path)
    args = parser.parse_args(argv)
    result = evaluate_run(args.run_dir, args.gold, args.canonical_text,
                          EvaluationMode(args.mode), args.inventory)
    text = json.dumps(result.to_dict(), indent=2) + '\n'
    if args.out:
        args.out.write_text(text)
    print(text, end='')
    return 0 if result.overall is Outcome.PASS else 1


if __name__ == '__main__':
    raise SystemExit(main())
