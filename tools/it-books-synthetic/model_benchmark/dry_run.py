#!/usr/bin/env python3
"""Synthetic offline dry run for the provider-neutral model evaluation harness."""
from __future__ import annotations

import hashlib
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from v6a_eval import (  # noqa: E402
    AnnotationStatus, Candidate, EvaluationMode, LexicalEvaluator, Occurrence, Span,
)

from capture import write_run  # noqa: E402

CANONICAL = 'RPC alpha\nNode beta\nRaft gamma\nFault tolerance delta\nMessage passing epsilon'
GOLD_MENTIONS = [
    ('gold:rpc', 'RPC', 'Concept'),
    ('gold:node', 'Node', 'Concept'),
    ('gold:raft', 'Raft', 'Concept'),
    ('gold:fault-tolerance', 'Fault tolerance', 'Concept'),
]


def _span(surface: str) -> Span:
    start = CANONICAL.index(surface)
    return Span(start, start + len(surface))


def _evidence(source_version='v1', generation='gen-1'):
    return {
        'sourceVersionId': source_version,
        'extractionGeneration': generation,
        'projectionDigest': 'sha256:' + 'a' * 64,
    }


def _candidate(candidate_id, surface, span, proposed_type='Concept', evidence=None):
    return Candidate(candidate_id=candidate_id, surface=surface, proposed_type=proposed_type,
                     document_span=span, evidence=_evidence() if evidence is None else evidence)


def synthetic_gold():
    return {'mentions': [
        {'id': gid, 'surface': surface, 'type': semantic_type,
         'span': {'start': _span(surface).start, 'end': _span(surface).end}}
        for gid, surface, semantic_type in GOLD_MENTIONS
    ]}


def synthetic_inventory():
    message = _span('Message passing')
    return [Occurrence('occ:message-passing', 'Message passing', 'Concept', message,
                       AnnotationStatus.AMBIGUOUS, 'lexical')]


def synthetic_candidates():
    rpc = _span('RPC')
    node = _span('Node')
    raft = _span('Raft')
    fault = _span('Fault tolerance')
    message = _span('Message passing')
    gamma_end = CANONICAL.index('gamma') + len('gamma')
    candidates = [
        _candidate('cand:rpc', 'RPC', rpc),
        _candidate('cand:node-wrong-type', 'Node', node, 'Algorithm'),
        _candidate('cand:raft-overlap', 'Raft gamma', Span(raft.start, gamma_end)),
        _candidate('cand:fault', 'Fault tolerance', fault),
        _candidate('cand:fault-duplicate', 'Fault tolerance', fault),
        _candidate('cand:ambiguous', 'Message passing', message),
        _candidate('cand:invalid-range', 'Out of range', Span(len(CANONICAL) + 10, len(CANONICAL) + 20)),
        _candidate('cand:missing-provenance', 'Node', node,
                   evidence={'sourceVersionId': '', 'extractionGeneration': 'gen-1',
                             'projectionDigest': 'sha256:' + 'a' * 64}),
    ]
    return candidates


def run_dry_run(out_dir: Path, provider='synthetic', model_id='synthetic',
                model_revision='synthetic-v1') -> dict:
    gold = synthetic_gold()
    candidates = synthetic_candidates()
    result = LexicalEvaluator().evaluate(
        gold, candidates, CANONICAL, 'v1', synthetic_inventory(),
        EvaluationMode.SELECTED_OCCURRENCE, metadata_labels=set())
    raw = [{
        'candidateId': c.candidate_id, 'surface': c.surface,
        'proposedType': c.proposed_type,
        'span': None if c.document_span is None else [c.document_span.start, c.document_span.end],
        'evidence': c.evidence,
    } for c in candidates]
    evaluated = result.to_dict()
    digest = lambda value: 'sha256:' + hashlib.sha256(
        json.dumps(value, sort_keys=True, separators=(',', ':')).encode('utf-8')).hexdigest()
    manifest = {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'synthetic-dry-run-v1',
        'profile': 'SYNTHETIC',
        'provider': provider,
        'modelId': model_id,
        'modelRevision': model_revision,
        'runtime': 'python',
        'quantization': 'none',
        'corpusDigest': digest(CANONICAL),
        'promptDigest': digest('synthetic-dry-run-prompt-v1'),
        'schemaDigest': digest('synthetic-dry-run-schema-v1'),
        'evaluatorVersion': 'v6a-layered-v1',
        'configurationDigest': digest({'mode': 'selected-occurrence', 'harness': 'v1'}),
        'harnessVersion': 'model-benchmark-dry-run-v1',
        'createdAt': '2026-11-29T00:00:00Z',
    }
    return write_run(Path(out_dir), manifest, raw, evaluated)


def main(argv=None):
    import argparse
    parser = argparse.ArgumentParser(description='Run the synthetic model-benchmark dry-run gate')
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--provider', default='synthetic')
    args = parser.parse_args(argv)
    record = run_dry_run(args.out, provider=args.provider)
    print(json.dumps(record, indent=2))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
