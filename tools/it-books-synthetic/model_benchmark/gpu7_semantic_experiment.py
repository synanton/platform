#!/usr/bin/env python3
"""GPU-7 semantic-only experiment runner (offline by default).

The model returns chunk-referenced text/type/confidence only. The deterministic
binder resolves canonical spans. This runner makes no provider call unless
--execute and --authorization-id are both supplied.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parents[1]
REPO = HERE.parents[2]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(TOOLS / 'knowledge-annotation'))
sys.path.insert(0, str(TOOLS / 'it-books-synthetic'))

from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_mentions  # noqa: E402
from gold_v2 import lexical_gold, lexical_inventory, load_gold_v2  # noqa: E402
from manifest import validate_manifest  # noqa: E402
from v6a_eval import Candidate, EvaluationMode, LexicalEvaluator, Span  # noqa: E402
from validate_gold_v2 import validate_dataset  # noqa: E402

GOLD = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/gold-v2-adjudicated.json'
CANONICAL = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'
PROMPT = REPO / 'docs/research/external-models/preflight/lexical-semantic-prompt-v1.txt'
SCHEMA = REPO / 'tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-strict-v1.schema.json'
DEFAULT_OUT = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-glm-5.3-flash-semantic-v1'
MODEL = 'glm-5.3-flash'
PROVIDER = 'opencode'
BASE_URL = os.environ.get('OPENCODE_BASE_URL', 'https://opencode.ai/zen/v1')
CHUNK_ID = 'canonical-full'
PROBE_CHUNK_ID = 'probe-chunk'
PROBE_TEXT = 'RPC is used by a node.'
MAX_CALLS = 2
MAX_SPEND_USD = 1.00
INPUT_CAP = 4000
OUTPUT_CAP = 16384
PRICE_IN_PER_M = 0.15
PRICE_OUT_PER_M = 0.50
EXPECTED_PROMPT_DIGEST = 'sha256:0eed53ddec1f1ce50ee44f777539ba0a1bcffd7f967d959f1830de540f1db9b5'
EXPECTED_SCHEMA_DIGEST = 'sha256:d3560af4e025cfbeaf5141383e4c773f71e67baa0f2737f67ce84a6076015acb'


class ProviderError(RuntimeError):
    def __init__(self, message, status=None, headers=None, raw=b'', latency=0.0):
        super().__init__(message)
        self.status = status
        self.headers = headers or {}
        self.raw = raw
        self.latency = latency


class ProtocolError(ValueError):
    pass


def _digest(value) -> str:
    payload = value if isinstance(value, str) else json.dumps(value, sort_keys=True, separators=(',', ':'))
    return 'sha256:' + hashlib.sha256(payload.encode('utf-8')).hexdigest()


def _utc_now() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace('+00:00', 'Z')


def precall_estimate(input_cap: int = INPUT_CAP, output_cap: int = OUTPUT_CAP) -> float:
    return (input_cap * PRICE_IN_PER_M + output_cap * PRICE_OUT_PER_M) / 1_000_000


def input_upper_bound(prompt: str, text: str) -> int:
    """Conservative pre-request token upper bound.

    Byte-level tokenizers cannot emit more tokens than UTF-8 bytes; add 128 for
    chat-template and role overhead. This is deliberately conservative.
    """
    return len((prompt + '\n' + text).encode('utf-8')) + 128


def assert_input_cap(prompt: str, text: str, cap: int = INPUT_CAP) -> None:
    bound = input_upper_bound(prompt, text)
    if bound > cap:
        raise ProtocolError(f'input upper bound {bound} exceeds cap {cap}')


def build_payload(prompt: str, schema: dict, chunk_id: str, text: str) -> dict:
    return {
        'model': MODEL,
        'messages': [
            {'role': 'system', 'content': prompt},
            {'role': 'user', 'content': f'chunk_id: {chunk_id}\n\n{text}'},
        ],
        'temperature': 0,
        'max_tokens': OUTPUT_CAP,
        'stream': False,
        'thinking': {'type': 'disabled'},
        'reasoning_effort': 'low',
        'response_format': {
            'type': 'json_schema',
            'json_schema': {
                'name': 'lexical_mentions_strict_v1',
                'strict': True,
                'schema': schema,
            },
        },
    }


def parse_result(content: str, expected_chunk_id: str) -> dict:
    try:
        result = json.loads(content)
    except json.JSONDecodeError as error:
        raise ProtocolError(f'invalid JSON: {error}') from error
    if not isinstance(result, dict) or set(result) != {'chunk_id', 'mentions'}:
        raise ProtocolError('result must contain exactly chunk_id and mentions')
    if result['chunk_id'] != expected_chunk_id:
        raise ProtocolError(f"chunk_id mismatch: {result['chunk_id']!r}")
    if not isinstance(result['mentions'], list):
        raise ProtocolError('mentions must be an array')
    for index, mention in enumerate(result['mentions']):
        if not isinstance(mention, dict) or set(mention) != {'text', 'type', 'confidence'}:
            raise ProtocolError(f'mention {index}: exactly text/type/confidence required')
        if not isinstance(mention['text'], str) or not mention['text']:
            raise ProtocolError(f'mention {index}: text must be non-empty')
        if mention['type'] not in {'Concept', 'Algorithm'}:
            raise ProtocolError(f'mention {index}: invalid type')
        confidence = mention['confidence']
        if isinstance(confidence, bool) or not isinstance(confidence, (int, float)) or \
                not 0 <= confidence <= 1:
            raise ProtocolError(f'mention {index}: confidence must be in [0, 1]')
    return result


def _usage_and_cost(data: dict) -> tuple[int, int, float, int]:
    usage = data.get('usage') or {}
    input_tokens = int(usage.get('prompt_tokens') or usage.get('input_tokens') or 0)
    output_tokens = int(usage.get('completion_tokens') or usage.get('output_tokens') or 0)
    details = usage.get('completion_tokens_details') or {}
    reasoning_tokens = int(details.get('reasoning_tokens') or 0)
    reported = usage.get('cost')
    cost = float(reported) if reported is not None else (
        input_tokens * PRICE_IN_PER_M + output_tokens * PRICE_OUT_PER_M) / 1_000_000
    return input_tokens, output_tokens, cost, reasoning_tokens


def validate_response(data: dict, expected_chunk_id: str) -> tuple[dict, str]:
    choice = (data.get('choices') or [{}])[0]
    finish_reason = choice.get('finish_reason')
    message = choice.get('message') or {}
    if message.get('reasoning_content'):
        raise ProtocolError('exposed reasoning_content is not allowed')
    if finish_reason == 'length':
        raise ProtocolError('truncated: finish_reason=length')
    if finish_reason not in (None, 'stop'):
        raise ProtocolError(f'unexpected finish_reason: {finish_reason}')
    content = message.get('content')
    if not isinstance(content, str) or not content.strip():
        raise ProtocolError('content is missing or empty')
    return parse_result(content, expected_chunk_id), finish_reason or ''


def bind_and_evaluate(gold: dict, canonical: str, result: dict) -> tuple[list[Candidate], dict, dict]:
    chunk = Chunk(CHUNK_ID, 0, len(canonical.encode('utf-16-le')) // 2)
    mentions = [ModelMention(item['text'], item['type'], item['confidence'])
                for item in result['mentions']]
    bound = bind_mentions(canonical, [chunk], result['chunk_id'], mentions)
    candidates = []
    for index, item in enumerate(bound, 1):
        if item.evidence_status is not EvidenceStatus.RESOLVED:
            continue
        candidates.append(Candidate(
            candidate_id=f'glm53f-sem-{index:04d}',
            surface=item.text,
            proposed_type=item.type,
            producer_track='lexical',
            document_span=Span(item.canonical_start, item.canonical_end),
            evidence={
                'sourceVersionId': gold['source']['sourceVersion'],
                'extractionGeneration': 'gpu7-glm-5.3-flash-semantic-v1',
                'projectionDigest': gold['source']['canonicalProjection']['digest'],
            },
        ))
    result_eval = LexicalEvaluator().evaluate(
        lexical_gold(gold), candidates, canonical, gold['source']['sourceVersion'],
        lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE)
    binder_summary = {
        'mentions': len(bound),
        'resolved': sum(1 for item in bound if item.evidence_status is EvidenceStatus.RESOLVED),
        'ambiguous': sum(1 for item in bound if item.evidence_status is EvidenceStatus.AMBIGUOUS),
        'notFound': sum(1 for item in bound if item.evidence_status is EvidenceStatus.NOT_FOUND),
        'invalidChunk': sum(1 for item in bound if item.evidence_status is EvidenceStatus.INVALID_CHUNK),
        'evidenceResolutionRate': (sum(1 for item in bound if item.evidence_status is EvidenceStatus.RESOLVED)
                                   / len(bound)) if bound else 0.0,
        'details': [{
            'text': item.text, 'type': item.type,
            'evidenceStatus': item.evidence_status.value,
            'canonicalStart': item.canonical_start,
            'canonicalEnd': item.canonical_end,
            'candidateSpans': item.candidate_spans,
            'reason': item.reason,
        } for item in bound],
    }
    return candidates, result_eval.to_dict(), binder_summary


def _post(payload: dict, key: str, timeout: int = 240):
    request = urllib.request.Request(BASE_URL.rstrip('/') + '/chat/completions',
                                     data=json.dumps(payload).encode('utf-8'),
                                     method='POST',
                                     headers={'Authorization': 'Bearer ' + key,
                                              'Content-Type': 'application/json',
                                              'User-Agent': 'synanton/1.0 (Synthesis & Semantics App)'})
    start = time.monotonic()
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, json.loads(response.read()), dict(response.headers), time.monotonic() - start
    except urllib.error.HTTPError as error:
        raw = error.read()
        raise ProviderError(f'HTTP {error.code}: {raw[:500].decode("utf-8", "replace")}',
                            status=error.code, headers=dict(error.headers), raw=raw,
                            latency=time.monotonic() - start) from error
    except Exception as error:
        raise ProviderError(f'{type(error).__name__}: {error}',
                            latency=time.monotonic() - start) from error


def _write_checksums(out_dir: Path) -> None:
    files = sorted(p for p in out_dir.rglob('*') if p.is_file() and p.name != 'SHA256SUMS')
    lines = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.relative_to(out_dir).as_posix()}"
             for p in files]
    (out_dir / 'SHA256SUMS').write_text('\n'.join(lines) + '\n')


def _write_artifacts(out_dir: Path, manifest: dict, raw: list, evaluated: dict) -> None:
    validate_manifest(manifest)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / 'raw-candidates.json').write_text(json.dumps(raw, indent=2, sort_keys=True) + '\n')
    (out_dir / 'evaluated-results.json').write_text(json.dumps(evaluated, indent=2, sort_keys=True) + '\n')
    (out_dir / 'manifest.json').write_text(json.dumps(manifest, indent=2, sort_keys=True) + '\n')


def _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
              calls, estimated_cost, outcome, canonical_digest, created_at=None) -> dict:
    return {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'gpu7-glm-5.3-flash-semantic-v1',
        'profile': 'GPU7',
        'provider': PROVIDER,
        'modelId': MODEL,
        'modelRevision': 'catalog-2026-11-29',
        'runtime': 'https-direct',
        'quantization': 'provider-managed',
        'corpusDigest': canonical_digest,
        'promptDigest': prompt_digest,
        'schemaDigest': schema_digest,
        'evaluatorVersion': 'layered-occurrence-v1',
        'configurationDigest': _digest({
            'model': MODEL, 'provider': PROVIDER, 'transport': 'direct-https',
            'scope': 'LEXICAL_ONLY', 'maxCalls': MAX_CALLS, 'inputCap': INPUT_CAP,
            'outputCap': OUTPUT_CAP, 'structuredOutput': 'json_schema',
            'binder': 'evidence_binder-v1',
        }),
        'harnessVersion': 'gold-v2-semantic-runner-v1',
        'createdAt': created_at or _utc_now(),
        'approvalId': authorization_id,
        'approvalRecord': 'docs/research/external-models/preflight/authorization-approval-v2.yaml',
        'external': {
            'providerId': PROVIDER,
            'modelId': MODEL,
            'baseUrl': BASE_URL,
            'pricingPolicy': 'catalog-2026-11-29 $0.15/$0.50 per M; hard cap $1.00',
        },
        'evaluationScope': 'LEXICAL_ONLY',
        'tracksEvaluated': ['LEXICAL'],
        'tracksDeferred': ['STRUCTURAL', 'METADATA'],
        'structuredOutput': {
            'mode': 'JSON_SCHEMA_RESPONSE_FORMAT',
            'claim': 'SCHEMA_REQUESTED_RESPONSE_VALIDATED',
            'requested': True,
            'strict': True,
            'responseValidated': True,
            'providerEnforcementProven': False,
            'schemaDigest': schema_digest,
        },
        'reasoning': {
            'exposedOutput': 'DISABLED_REQUESTED',
            'reasoningEffort': 'low',
        },
        'binder': {
            'implementation': 'evidence_binder.py',
            'version': 'v1',
            'ownsCanonicalOffsets': True,
        },
        'goldDatasetId': validation['datasetId'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'goldDatasetDigest': gold['datasetDigest'],
        'budget': {
            'maxCalls': MAX_CALLS,
            'callsUsed': len(calls),
            'inputCap': INPUT_CAP,
            'outputCap': OUTPUT_CAP,
            'maxSpendUsd': MAX_SPEND_USD,
            'preCallEstimateUsd': precall_estimate(),
            'estimatedSpendUsd': estimated_cost,
        },
        'providerCallCount': len(calls),
        'requestIds': [call.get('requestId', '') for call in calls],
        'outcome': outcome,
    }


def _blocked(out_dir: Path, manifest: dict, calls: list, reason: str, call_record: dict) -> dict:
    evaluated = {'scope': 'LEXICAL_ONLY', 'outcome': 'BLOCKED', 'reason': reason,
                 'callsUsed': len(calls), 'binder': None}
    _write_artifacts(out_dir, manifest, [], evaluated)
    postflight = {
        'status': 'BLOCKED', 'reason': reason, 'provider': PROVIDER, 'model': MODEL,
        'transport': 'direct-https', 'callsUsed': len(calls), 'callCap': MAX_CALLS,
        'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': sum(c.get('costUsd', 0.0) for c in calls),
        'calls': calls, 'evaluation': evaluated, 'timestamp': _utc_now(),
    }
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    (out_dir / 'report.md').write_text(
        '# GPU-7 Semantic Experiment\n\n**Status:** BLOCKED\n\n'
        f'**Reason:** {reason}\n\nNo further provider calls were made. No fallback, retry, or additional extraction stage occurred.\n')
    _write_checksums(out_dir)
    return postflight


def run(out_dir: Path, authorization_id: str) -> dict:
    if not authorization_id:
        raise ValueError('authorization-id is required for execution')
    out_dir = Path(out_dir)
    if out_dir.exists() and any(out_dir.iterdir()):
        raise FileExistsError(f'refusing to overwrite {out_dir}')
    prompt = PROMPT.read_text()
    schema = json.loads(SCHEMA.read_text())
    prompt_digest = _digest(prompt)
    schema_digest = _digest(SCHEMA.read_text())
    if prompt_digest != EXPECTED_PROMPT_DIGEST:
        raise ValueError(f'prompt digest mismatch: {prompt_digest}')
    if schema_digest != EXPECTED_SCHEMA_DIGEST:
        raise ValueError(f'schema digest mismatch: {schema_digest}')
    key = os.environ.get('OPENCODE_API_KEY', '').strip()
    if not key:
        raise ProviderError('OPENCODE_API_KEY is not set')
    gold = load_gold_v2(GOLD)
    validation = validate_dataset(gold)
    canonical = CANONICAL.read_text()
    canonical_digest = _digest(canonical)
    if canonical_digest != gold['source']['canonicalProjection']['digest']:
        raise ValueError('canonical digest mismatch')
    try:
        assert_input_cap(prompt, PROBE_TEXT)
        assert_input_cap(prompt, canonical)
    except ProtocolError as error:
        out_dir.mkdir(parents=True, exist_ok=True)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             [], 0.0, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, [], f'input cap failed: {error}',
                        {'callId': 'preflight', 'error': str(error), 'timestamp': _utc_now(),
                         'inputTokens': 0, 'outputTokens': 0, 'reasoningTokens': 0, 'costUsd': 0.0})
    estimate = precall_estimate()
    if estimate * MAX_CALLS > MAX_SPEND_USD:
        raise ValueError('pre-call estimate exceeds spend cap')

    if input_upper_bound(prompt, PROBE_TEXT) > INPUT_CAP:
        raise ValueError('probe input upper bound exceeds 4000 tokens')
    if input_upper_bound(prompt, canonical) > INPUT_CAP:
        raise ValueError('extraction input upper bound exceeds 4000 tokens')
    out_dir.mkdir(parents=True, exist_ok=True)
    calls = []
    total_cost = 0.0
    probe_payload = build_payload(prompt, schema, PROBE_CHUNK_ID, PROBE_TEXT)
    try:
        status, data, headers, latency = _post(probe_payload, key)
    except ProviderError as error:
        record = {'callId': 'probe-01', 'error': str(error), 'timestamp': _utc_now(),
                  'inputTokens': 0, 'outputTokens': 0, 'reasoningTokens': 0, 'costUsd': 0.0}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'probe provider error: {error}', record)
    probe_raw = out_dir / 'provider-call-01-probe.json'
    probe_raw.write_text(json.dumps(data, indent=2, sort_keys=True) + '\n')
    input_tokens, output_tokens, cost, reasoning_tokens = _usage_and_cost(data)
    total_cost += cost
    if total_cost > MAX_SPEND_USD:
        record = {'callId': 'probe-01', 'error': 'actual spend exceeds cap',
                  'timestamp': _utc_now(), 'inputTokens': input_tokens,
                  'outputTokens': output_tokens, 'reasoningTokens': reasoning_tokens,
                  'costUsd': cost}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'probe actual spend exceeds cap', record)
    record = {
        'callId': 'probe-01', 'requestId': data.get('id') or headers.get('x-request-id', ''),
        'httpStatus': status, 'model': data.get('model', MODEL), 'latencyS': latency,
        'inputTokens': input_tokens, 'outputTokens': output_tokens,
        'reasoningTokens': reasoning_tokens, 'costUsd': cost,
        'rawResponse': probe_raw.name, 'timestamp': _utc_now(),
    }
    calls.append(record)
    if input_tokens > INPUT_CAP or output_tokens > OUTPUT_CAP:
        record['error'] = 'token cap exceeded'
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'probe token cap exceeded', record)
    try:
        validate_response(data, PROBE_CHUNK_ID)
    except ProtocolError as error:
        record['error'] = str(error)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'probe failed: {error}', record)
    record['structuredOutputValid'] = True
    record['finishReason'] = (data.get('choices') or [{}])[0].get('finish_reason')

    extraction_payload = build_payload(prompt, schema, CHUNK_ID, canonical)
    if total_cost + estimate > MAX_SPEND_USD:
        record = {'callId': 'extraction-02', 'error': 'pre-call spend estimate exceeds cap',
                  'timestamp': _utc_now(), 'inputTokens': 0, 'outputTokens': 0,
                  'reasoningTokens': 0, 'costUsd': 0.0}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'pre-call spend estimate exceeds cap', record)
    try:
        status, data, headers, latency = _post(extraction_payload, key)
    except ProviderError as error:
        record = {'callId': 'extraction-02', 'error': str(error), 'timestamp': _utc_now(),
                  'inputTokens': 0, 'outputTokens': 0, 'reasoningTokens': 0, 'costUsd': 0.0}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'extraction provider error: {error}', record)
    extraction_raw = out_dir / 'provider-call-02-extraction.json'
    extraction_raw.write_text(json.dumps(data, indent=2, sort_keys=True) + '\n')
    input_tokens, output_tokens, cost, reasoning_tokens = _usage_and_cost(data)
    total_cost += cost
    if total_cost > MAX_SPEND_USD:
        record = {'callId': 'extraction-02', 'error': 'actual spend exceeds cap',
                  'timestamp': _utc_now(), 'inputTokens': input_tokens,
                  'outputTokens': output_tokens, 'reasoningTokens': reasoning_tokens,
                  'costUsd': cost}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'extraction actual spend exceeds cap', record)
    record = {
        'callId': 'extraction-02', 'requestId': data.get('id') or headers.get('x-request-id', ''),
        'httpStatus': status, 'model': data.get('model', MODEL), 'latencyS': latency,
        'inputTokens': input_tokens, 'outputTokens': output_tokens,
        'reasoningTokens': reasoning_tokens, 'costUsd': cost,
        'rawResponse': extraction_raw.name, 'timestamp': _utc_now(),
    }
    calls.append(record)
    if input_tokens > INPUT_CAP or output_tokens > OUTPUT_CAP:
        record['error'] = 'token cap exceeded'
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'extraction token cap exceeded', record)
    try:
        result, finish_reason = validate_response(data, CHUNK_ID)
    except ProtocolError as error:
        record['error'] = str(error)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                             calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'extraction failed: {error}', record)
    record['structuredOutputValid'] = True
    record['finishReason'] = finish_reason

    candidates, evaluated, binder_summary = bind_and_evaluate(gold, canonical, result)
    evaluated['binder'] = binder_summary
    manifest = _manifest(gold, validation, prompt_digest, schema_digest, authorization_id,
                         calls, total_cost, evaluated['outcome'], canonical_digest)
    _write_artifacts(out_dir, manifest,
                     [{'candidateId': c.candidate_id, 'track': 'LEXICAL', 'surface': c.surface,
                       'proposedType': c.proposed_type,
                       'span': [c.document_span.start, c.document_span.end],
                       'evidence': c.evidence} for c in candidates], evaluated)
    postflight = {
        'status': 'COMPLETE', 'provider': PROVIDER, 'model': MODEL, 'transport': 'direct-https',
        'callsUsed': len(calls), 'callCap': MAX_CALLS, 'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': total_cost, 'calls': calls, 'binder': binder_summary,
        'evaluation': {'outcome': evaluated['outcome'], 'metrics': evaluated['metrics']},
        'timestamp': _utc_now(),
    }
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    report = [
        '# GPU-7 Semantic-Only Experiment', '', f"**Status:** {evaluated['outcome']}",
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f'**Provider/model:** `{PROVIDER}` / `{MODEL}`',
        f'**Calls:** {len(calls)} / {MAX_CALLS}',
        f'**Estimated spend:** ${total_cost:.6f} / ${MAX_SPEND_USD:.2f}', '',
        '## Binder', '',
        f"- Mentions: {binder_summary['mentions']}",
        f"- Resolved: {binder_summary['resolved']}",
        f"- Ambiguous: {binder_summary['ambiguous']}",
        f"- Not found: {binder_summary['notFound']}",
        f"- Evidence resolution rate: {binder_summary['evidenceResolutionRate']:.3f}", '',
        '## Semantic evaluation', '',
        f"- Outcome: `{evaluated['outcome']}`",
        f"- Exact span+type matches: {evaluated['metrics']['exactSpanTypeMatches']}",
        f"- Gold lexical positives: {evaluated['metrics']['goldLexicalOccurrences']}",
        f"- Evidence invalid: {evaluated['metrics']['evidenceInvalid']}",
        '', 'Structured output was schema-requested via response_format and response-validated; provider-constrained generation is not independently proven.',
        '', 'No fallback, retry, additional provider call, GPU allocation, V6-A/V6-B execution, or Gold mutation occurred.',
    ]
    (out_dir / 'report.md').write_text('\n'.join(report) + '\n')
    _write_checksums(out_dir)
    return postflight


def finalize_existing(out_dir: Path, authorization_id: str) -> dict:
    """Build the immutable package from raw responses without provider calls."""
    out_dir = Path(out_dir)
    if not out_dir.is_dir():
        raise FileNotFoundError(out_dir)
    if (out_dir / 'manifest.json').exists():
        raise FileExistsError(f'run already has a manifest: {out_dir}')
    prompt = PROMPT.read_text()
    schema_digest = _digest(SCHEMA.read_text())
    prompt_digest = _digest(prompt)
    if prompt_digest != EXPECTED_PROMPT_DIGEST:
        raise ValueError(f'prompt digest mismatch: {prompt_digest}')
    if schema_digest != EXPECTED_SCHEMA_DIGEST:
        raise ValueError(f'schema digest mismatch: {schema_digest}')
    gold = load_gold_v2(GOLD)
    validation = validate_dataset(gold)
    canonical = CANONICAL.read_text()
    canonical_digest = _digest(canonical)
    if canonical_digest != gold['source']['canonicalProjection']['digest']:
        raise ValueError('canonical digest mismatch')
    probe_path = out_dir / 'provider-call-01-probe.json'
    extraction_path = out_dir / 'provider-call-02-extraction.json'
    probe_data = json.loads(probe_path.read_text())
    extraction_data = json.loads(extraction_path.read_text())
    calls = []
    for call_id, path, data, expected_chunk in (
            ('probe-01', probe_path, probe_data, PROBE_CHUNK_ID),
            ('extraction-02', extraction_path, extraction_data, CHUNK_ID)):
        input_tokens, output_tokens, cost, reasoning_tokens = _usage_and_cost(data)
        record = {
            'callId': call_id,
            'requestId': data.get('id', ''),
            'httpStatus': 200,
            'model': data.get('model', MODEL),
            'latencyS': None,
            'latencyNote': 'not persisted before finalization',
            'inputTokens': input_tokens,
            'outputTokens': output_tokens,
            'reasoningTokens': reasoning_tokens,
            'costUsd': cost,
            'rawResponse': path.name,
            'rawResponseDigest': 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest(),
            'timestamp': datetime.fromtimestamp(path.stat().st_mtime, timezone.utc)
                .replace(microsecond=0).isoformat().replace('+00:00', 'Z'),
        }
        try:
            result, finish_reason = validate_response(data, expected_chunk)
            record['structuredOutputValid'] = True
            record['finishReason'] = finish_reason
            record['contentDigest'] = _digest((data.get('choices') or [{}])[0]
                                              .get('message', {}).get('content') or '')
        except ProtocolError as error:
            record['structuredOutputValid'] = False
            record['error'] = str(error)
        calls.append(record)
    total_cost = sum(call['costUsd'] for call in calls)
    started_at = min(call['timestamp'] for call in calls)
    finished_at = max(call['timestamp'] for call in calls)
    if total_cost > MAX_SPEND_USD:
        raise ProtocolError(f'actual spend exceeds cap: {total_cost}')
    try:
        result, _ = validate_response(extraction_data, CHUNK_ID)
    except ProtocolError as error:
        manifest = _manifest(gold, validation, prompt_digest, schema_digest,
                             authorization_id, calls, total_cost, 'BLOCKED', canonical_digest,
                             created_at=started_at)
        return _blocked(out_dir, manifest, calls, f'extraction invalid: {error}', calls[-1])
    candidates, evaluated, binder_summary = bind_and_evaluate(gold, canonical, result)
    evaluated['binder'] = binder_summary
    manifest = _manifest(gold, validation, prompt_digest, schema_digest,
                         authorization_id, calls, total_cost, evaluated['outcome'],
                         canonical_digest, created_at=started_at)
    _write_artifacts(out_dir, manifest,
                     [{'candidateId': c.candidate_id, 'track': 'LEXICAL',
                       'surface': c.surface, 'proposedType': c.proposed_type,
                       'span': [c.document_span.start, c.document_span.end],
                       'evidence': c.evidence} for c in candidates], evaluated)
    postflight = {
        'status': 'COMPLETE',
        'provider': PROVIDER,
        'model': MODEL,
        'transport': 'direct-https',
        'callsUsed': len(calls),
        'callCap': MAX_CALLS,
        'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': total_cost,
        'calls': calls,
        'binder': binder_summary,
        'evaluation': {'outcome': evaluated['outcome'], 'metrics': evaluated['metrics']},
        'finalizedFromRaw': True,
        'timestamp': finished_at,
    }
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    report = [
        '# GPU-7 Semantic-Only Experiment',
        '',
        f"**Status:** {evaluated['outcome']}",
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f'**Provider/model:** `{PROVIDER}` / `{MODEL}`',
        f'**Calls:** {len(calls)} / {MAX_CALLS}',
        f'**Estimated spend:** ${total_cost:.6f} / ${MAX_SPEND_USD:.2f}',
        '',
        '## Binder',
        '',
        f"- Mentions: {binder_summary['mentions']}",
        f"- Resolved: {binder_summary['resolved']}",
        f"- Ambiguous: {binder_summary['ambiguous']}",
        f"- Not found: {binder_summary['notFound']}",
        f"- Invalid chunk: {binder_summary['invalidChunk']}",
        f"- Evidence resolution rate: {binder_summary['evidenceResolutionRate']:.3f}",
        '',
        '## Semantic evaluation',
        '',
        f"- Outcome: `{evaluated['outcome']}`",
        f"- Exact span matches: {evaluated['metrics']['exactSpanMatches']}",
        f"- Exact span+type matches: {evaluated['metrics']['exactSpanTypeMatches']}",
        f"- Exact span wrong type: {evaluated['metrics']['exactSpanWrongType']}",
        f"- Gold lexical positives: {evaluated['metrics']['goldLexicalOccurrences']}",
        f"- Unmatched gold positives (false negatives): {max(0, evaluated['metrics']['goldLexicalOccurrences'] - evaluated['metrics']['exactSpanTypeMatches'])}",
        f"- False positives (invalid/unannotated candidates): {evaluated['metrics']['invalidCandidates'] + evaluated['metrics']['validUnannotated']}",
        f"- Exact span recall: {evaluated['metrics']['exactSpanTypeRecall']:.3f}",
        f"- Type accuracy on exact span: {evaluated['metrics']['typeAccuracyOnExactSpan']:.3f}",
        f"- Evidence invalid: {evaluated['metrics']['evidenceInvalid']}",
        f"- Duplicates: {evaluated['metrics']['duplicates']}",
        f"- Candidate-level ambiguous: {evaluated['metrics']['ambiguous']}",
        f"- Out of scope: {evaluated['metrics']['outOfScope']}",
        f"- Binder-unscored ambiguous mentions: {binder_summary['ambiguous']}",
        f"- Binder not found: {binder_summary['notFound']}",
        f"- Binder invalid chunk: {binder_summary['invalidChunk']}",
        '',
        'Structured output was schema-requested via `response_format` and response-validated; provider-constrained generation is not independently proven.',
        '',
        'Per-call latency was not persisted before finalization; `postflight.json` records it as unavailable rather than zero.',
        '',
        'The package was finalized from the original raw responses. No additional provider call, retry, fallback, GPU allocation, V6-A/V6-B execution, or Gold mutation occurred.',
    ]
    (out_dir / 'report.md').write_text('\n'.join(report) + '\n')
    _write_checksums(out_dir)
    return postflight


def main(argv=None):
    parser = argparse.ArgumentParser(description='GPU-7 semantic-only experiment (offline by default)')
    parser.add_argument('--out', type=Path, default=DEFAULT_OUT)
    parser.add_argument('--authorization-id')
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--finalize-raw', action='store_true')
    args = parser.parse_args(argv)
    if args.finalize_raw:
        print(json.dumps(finalize_existing(args.out, args.authorization_id or ''),
                         indent=2, sort_keys=True))
        return 0
    if not args.execute:
        print(json.dumps({'mode': 'offline', 'providerCalls': 0,
                          'preCallEstimateUsd': precall_estimate(),
                          'maxCalls': MAX_CALLS, 'message': 'No provider call made.'}, indent=2))
        return 0
    print(json.dumps(run(args.out, args.authorization_id or ''), indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
