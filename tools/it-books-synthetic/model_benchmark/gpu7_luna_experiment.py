#!/usr/bin/env python3
"""GPT-6 Luna contextual semantic experiment (Responses API), offline by default."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.request

import yaml
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOLS = HERE.parents[1]
REPO = HERE.parents[2]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(TOOLS / 'knowledge-annotation'))
sys.path.insert(0, str(TOOLS / 'it-books-synthetic'))

from evidence_binder import Chunk, EvidenceStatus, ModelMention, bind_contextual_mentions  # noqa: E402
from gold_v2 import lexical_gold, lexical_inventory, load_gold_v2  # noqa: E402
from manifest import validate_manifest  # noqa: E402
from v6a_eval import Candidate, EvaluationMode, LexicalEvaluator, Span  # noqa: E402
from validate_gold_v2 import validate_dataset  # noqa: E402

GOLD = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/gold-v2-adjudicated.json'
CANONICAL = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'
PROMPT = REPO / 'docs/research/external-models/preflight/lexical-context-prompt-v1.txt'
OCCURRENCE_PROMPT = REPO / 'docs/research/external-models/occurrence-enumeration/occurrence-prompt-v1.txt'
PROMPT_V2 = REPO / 'docs/research/external-models/occurrence-enumeration/occurrence-prompt-v2.txt'
SCHEMA = REPO / 'tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-context-v1.schema.json'
DEFAULT_OUT = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-gpt-6-luna-context-v1'
MODEL = 'gpt-6-luna'
MODEL_ID = 'openai/gpt-6-luna'
PROVIDER = 'opencode'
BASE_URL = 'https://opencode.ai/inference/openai/v1'
CHUNK_ID = 'canonical-full'
PROBE_CHUNK_ID = 'probe-chunk'
PROBE_TEXT = 'RPC is used by a node.'
MAX_CALLS = 2
MAX_SPEND_USD = 0.25
INPUT_CAP = 8000
OUTPUT_CAP = 16384
PRICE_IN_PER_M = 0.10
PRICE_OUT_PER_M = 0.50
EXPECTED_PROMPT_DIGEST = 'sha256:561f885ef1212317d586f1823180061c4dc9a04c884be147008cfaa8b5cec002'
EXPECTED_OCCURRENCE_PROMPT_DIGEST = 'sha256:9532b18dde7254e45b60ce615ef84c16c2aa905a5d6be7b755d9bf863945bd72'
EXPECTED_PROMPT_V2_DIGEST = 'sha256:3dd9412bc9bbff63ea25e6002416a6872980bd21e63a58ab0247a0749dc79f63'
EXPECTED_SCHEMA_DIGEST = 'sha256:c339e91ff988075754ee159139e2194d118214078cb35c95673ae9037fe85475'
CONTEXT_RUN_ID = 'gpu7-gpt-6-luna-context-v1'
OCCURRENCE_RUN_ID = 'gpu7-gpt-6-luna-occurrence-v2'
PROMPT_V2_RUN_ID = 'gpu7-gpt-6-luna-prompt-v2-8k'
CONTEXT_APPROVAL_RECORD = 'docs/research/external-models/preflight/authorization-approval-luna.yaml'
OCCURRENCE_APPROVAL_RECORD = 'docs/research/external-models/preflight/authorization-approval-luna-occurrence.yaml'
PROMPT_V2_APPROVAL_RECORD = 'docs/research/external-models/preflight/authorization-approval-luna-prompt-v2.yaml'
RUN_ID = CONTEXT_RUN_ID
APPROVAL_RECORD = CONTEXT_APPROVAL_RECORD
PROMPT_VARIANT = 'v1'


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


def assert_generation_identity(run_id: str, extraction_generation: str,
                               candidate_generations=()) -> None:
    if not extraction_generation:
        raise ProtocolError('extractionGeneration is required')
    if extraction_generation != run_id:
        raise ProtocolError(f'extractionGeneration {extraction_generation} does not match runId {run_id}')
    mismatched = sorted({generation for generation in candidate_generations
                         if generation != extraction_generation})
    if mismatched:
        raise ProtocolError(f'candidate extractionGeneration mismatch: {mismatched}')


def input_upper_bound(prompt: str, text: str) -> int:
    return len((prompt + '\n' + text).encode('utf-8')) + 128


def assert_input_cap(prompt: str, text: str, cap: int = INPUT_CAP) -> None:
    bound = input_upper_bound(prompt, text)
    if bound > cap:
        raise ProtocolError(f'input upper bound {bound} exceeds cap {cap}')


def precall_estimate(input_cap: int = INPUT_CAP, output_cap: int = OUTPUT_CAP) -> float:
    return (input_cap * PRICE_IN_PER_M + output_cap * PRICE_OUT_PER_M) / 1_000_000


def build_payload(prompt: str, schema: dict, chunk_id: str, text: str) -> dict:
    return {
        'model': MODEL,
        'input': [
            {'role': 'system', 'content': [{'type': 'input_text', 'text': prompt}]},
            {'role': 'user', 'content': [{'type': 'input_text',
                                          'text': f'chunk_id: {chunk_id}\n\n{text}'}]},
        ],
        'max_output_tokens': OUTPUT_CAP,
        'reasoning': {'effort': 'none'},
        'text': {
            'format': {
                'type': 'json_schema',
                'name': 'lexical_mentions_context_v1',
                'schema': schema,
                'strict': True,
            }
        },
        'store': False,
    }


def parse_context_result(content: str, expected_chunk_id: str) -> dict:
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
        if not isinstance(mention, dict) or set(mention) != {
                'text', 'type', 'confidence', 'evidence_quote'}:
            raise ProtocolError(f'mention {index}: exactly text/type/confidence/evidence_quote required')
        if not isinstance(mention['text'], str) or not mention['text']:
            raise ProtocolError(f'mention {index}: text must be non-empty')
        if mention['type'] not in {'Concept', 'Algorithm'}:
            raise ProtocolError(f'mention {index}: invalid type')
        confidence = mention['confidence']
        if isinstance(confidence, bool) or not isinstance(confidence, (int, float)) or \
                not 0 <= confidence <= 1:
            raise ProtocolError(f'mention {index}: confidence must be in [0, 1]')
        if not isinstance(mention['evidence_quote'], str) or not mention['evidence_quote']:
            raise ProtocolError(f'mention {index}: evidence_quote must be non-empty')
    return result


def _output_text(data: dict) -> tuple[str, str, int]:
    status = data.get('status', '')
    if status == 'incomplete' or data.get('incomplete_details'):
        raise ProtocolError(f'incomplete response: {data.get("incomplete_details")}')
    parts = []
    reasoning_items = 0
    for item in data.get('output', []) or []:
        if item.get('type') == 'reasoning':
            reasoning_items += 1
            if item.get('summary') or item.get('content'):
                raise ProtocolError('exposed reasoning output is not allowed')
        if item.get('type') == 'message':
            for content in item.get('content', []) or []:
                if content.get('type') in ('output_text', 'text'):
                    parts.append(content.get('text', ''))
    text = ''.join(parts) or data.get('output_text') or ''
    if not isinstance(text, str) or not text.strip():
        raise ProtocolError('response contains no output text')
    return text, status or 'completed', reasoning_items


def _usage_and_cost(data: dict) -> tuple[int, int, float, int]:
    usage = data.get('usage') or {}
    input_tokens = int(usage.get('input_tokens') or usage.get('prompt_tokens') or 0)
    output_tokens = int(usage.get('output_tokens') or usage.get('completion_tokens') or 0)
    details = usage.get('output_tokens_details') or usage.get('completion_tokens_details') or {}
    reasoning_tokens = int(details.get('reasoning_tokens') or 0)
    reported = usage.get('cost')
    cost = float(reported) if reported is not None else (
        input_tokens * PRICE_IN_PER_M + output_tokens * PRICE_OUT_PER_M) / 1_000_000
    return input_tokens, output_tokens, cost, reasoning_tokens


def _post(payload: dict, key: str, timeout: int = 240):
    request = urllib.request.Request(
        BASE_URL.rstrip('/') + '/responses',
        data=json.dumps(payload).encode('utf-8'), method='POST',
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


def _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
              extraction_generation, calls, cost, outcome, canonical_digest,
              created_at=None) -> dict:
    return {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': RUN_ID,
        'extractionGeneration': extraction_generation,
        'profile': 'GPU7',
        'provider': PROVIDER,
        'modelId': MODEL,
        'modelRevision': MODEL_ID,
        'runtime': 'https-responses',
        'quantization': 'provider-managed',
        'corpusDigest': canonical_digest,
        'promptDigest': prompt_digest,
        'schemaDigest': schema_digest,
        'evaluatorVersion': 'layered-occurrence-v1',
        'configurationDigest': _digest({
            'model': MODEL, 'provider': PROVIDER, 'api': 'responses',
            'baseUrl': BASE_URL, 'scope': 'LEXICAL_ONLY', 'maxCalls': MAX_CALLS,
            'inputCap': INPUT_CAP, 'outputCap': OUTPUT_CAP,
            'reasoningEffort': 'none', 'binder': 'contextual-v1',
            'promptVariant': PROMPT_VARIANT,
        }),
        'harnessVersion': 'gold-v2-luna-runner-v1',
        'createdAt': created_at or _utc_now(),
        'approvalId': approval_id,
        'approvalRecord': APPROVAL_RECORD,
        'external': {
            'providerId': PROVIDER,
            'modelId': MODEL,
            'canonicalModelId': MODEL_ID,
            'baseUrl': BASE_URL,
            'api': 'responses',
            'pricingPolicy': 'catalog $0.10/$0.50 per M; hard cap $0.25',
        },
        'evaluationScope': 'LEXICAL_ONLY',
        'tracksEvaluated': ['LEXICAL'],
        'tracksDeferred': ['STRUCTURAL', 'METADATA'],
        'structuredOutput': {
            'mode': 'RESPONSES_JSON_SCHEMA',
            'requested': True,
            'strict': True,
            'schemaDigest': schema_digest,
            'claim': 'SCHEMA_REQUESTED_RESPONSE_VALIDATED',
            'providerEnforcementProven': False,
            'responseValidated': outcome != 'BLOCKED',
        },
        'reasoning': {'exposedOutput': 'DISABLED_REQUESTED', 'reasoningEffort': 'none'},
        'binder': {'implementation': 'evidence_binder.py', 'version': 'contextual-v1',
                   'ownsCanonicalOffsets': True},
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
            'estimatedSpendUsd': cost,
        },
        'providerCallCount': len(calls),
        'requestIds': [call.get('requestId', '') for call in calls],
        'outcome': outcome,
    }


def _bind_and_evaluate(gold, canonical, result, extraction_generation):
    chunk = Chunk(CHUNK_ID, 0, len(canonical.encode('utf-16-le')) // 2)
    mentions = [ModelMention(item['text'], item['type'], item['confidence'],
                             item['evidence_quote']) for item in result['mentions']]
    bound = bind_contextual_mentions(canonical, [chunk], result['chunk_id'], mentions)
    candidates = []
    for index, item in enumerate(bound, 1):
        if item.evidence_status is not EvidenceStatus.RESOLVED:
            continue
        candidates.append(Candidate(
            candidate_id=f'luna-ctx-{index:04d}', surface=item.text,
            proposed_type=item.type, producer_track='lexical',
            document_span=Span(item.canonical_start, item.canonical_end),
            evidence={
                'sourceVersionId': gold['source']['sourceVersion'],
                'extractionGeneration': extraction_generation,
                'projectionDigest': gold['source']['canonicalProjection']['digest'],
            }))
    evaluated = LexicalEvaluator().evaluate(
        lexical_gold(gold), candidates, canonical, gold['source']['sourceVersion'],
        lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE).to_dict()
    statuses = {}
    for item in bound:
        statuses[item.evidence_status.value] = statuses.get(item.evidence_status.value, 0) + 1
    summary = {
        'mentions': len(bound),
        'statuses': statuses,
        'resolved': statuses.get('RESOLVED', 0),
        'ambiguous': statuses.get('AMBIGUOUS', 0),
        'quoteNotFound': statuses.get('QUOTE_NOT_FOUND', 0),
        'textNotInQuote': statuses.get('TEXT_NOT_IN_QUOTE', 0),
        'invalidChunk': statuses.get('INVALID_CHUNK', 0),
        'evidenceResolutionRate': statuses.get('RESOLVED', 0) / len(bound) if bound else 0.0,
        'details': [{
            'text': item.text, 'type': item.type,
            'evidenceStatus': item.evidence_status.value,
            'canonicalStart': item.canonical_start,
            'canonicalEnd': item.canonical_end,
            'quote': item.evidence_quote,
            'reason': item.reason,
        } for item in bound],
    }
    return candidates, evaluated, summary


def _blocked(out_dir, manifest, calls, reason):
    evaluated = {'scope': 'LEXICAL_ONLY', 'outcome': 'BLOCKED', 'reason': reason,
                 'callsUsed': len(calls), 'binder': None}
    _write_artifacts(out_dir, manifest, [], evaluated)
    postflight = {'status': 'BLOCKED', 'reason': reason, 'provider': PROVIDER,
                  'model': MODEL, 'api': 'responses', 'callsUsed': len(calls),
                  'callCap': MAX_CALLS, 'spendCapUsd': MAX_SPEND_USD,
                  'estimatedSpendUsd': sum(c.get('costUsd', 0.0) for c in calls),
                  'calls': calls, 'evaluation': evaluated, 'timestamp': _utc_now()}
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    (out_dir / 'report.md').write_text(
        '# GPT-6 Luna Contextual Experiment\n\n**Status:** BLOCKED\n\n'
        f'**Reason:** {reason}\n\nNo retry, fallback, or additional provider call occurred.\n')
    _write_checksums(out_dir)
    return postflight


class ApprovalError(ValueError):
    pass


def verify_v3_approval(path: Path, prompt_digest: str, schema_digest: str,
                       canonical_digest: str, gold_digest: str) -> dict:
    path = Path(path)
    if not path.is_file():
        raise ApprovalError(f'approval artifact not found: {path}')
    approval = yaml.safe_load(path.read_text())
    expected = {
        'status': 'APPROVED',
        'experiment_id': 'E2-GPU7-GPT6LUNA-CTX-V3',
        'provider': 'opencode',
        'model': 'gpt-6-luna',
        'canonical_model_id': 'openai/gpt-6-luna',
        'api': 'responses',
        'base_url': 'https://opencode.ai/inference/openai/v1',
        'calls_max': 2,
        'input_tokens_max': 8000,
        'output_tokens_max': 16384,
        'spend_usd_max': 0.25,
        'fallback': 'NONE',
        'reasoning_effort': 'none',
    }
    for field, value in expected.items():
        if approval.get(field) != value:
            raise ApprovalError(f'approval {field} mismatch: {approval.get(field)!r} != {value!r}')
    if not approval.get('authorization_id'):
        raise ApprovalError('approval authorization_id is missing')
    evaluation = approval.get('evaluation') or {}
    if evaluation.get('dataset_digest') != gold_digest:
        raise ApprovalError('approval Gold digest mismatch')
    if evaluation.get('scope') != 'LEXICAL_ONLY':
        raise ApprovalError('approval scope mismatch')
    preflight = approval.get('preflight') or {}
    if preflight.get('prompt_sha256') != prompt_digest[len('sha256:'):]:
        raise ApprovalError('approval prompt digest mismatch')
    if preflight.get('schema_sha256') != schema_digest[len('sha256:'):]:
        raise ApprovalError('approval schema digest mismatch')
    if preflight.get('canonical_sha256') != canonical_digest[len('sha256:'):]:
        raise ApprovalError('approval canonical digest mismatch')
    return approval


def run(out_dir: Path, approval_id: str, occurrence: bool = False,
        prompt_v2: bool = False, approval_file: Path | None = None) -> dict:
    global RUN_ID, APPROVAL_RECORD, PROMPT_VARIANT
    if prompt_v2:
        RUN_ID = PROMPT_V2_RUN_ID
        APPROVAL_RECORD = PROMPT_V2_APPROVAL_RECORD
        PROMPT_VARIANT = 'v2'
    elif occurrence:
        RUN_ID = OCCURRENCE_RUN_ID
        APPROVAL_RECORD = OCCURRENCE_APPROVAL_RECORD
        PROMPT_VARIANT = 'v1-occurrence'
    else:
        RUN_ID = CONTEXT_RUN_ID
        APPROVAL_RECORD = CONTEXT_APPROVAL_RECORD
        PROMPT_VARIANT = 'v1'
    extraction_generation = RUN_ID
    assert_generation_identity(RUN_ID, extraction_generation)
    if not approval_id:
        raise ValueError('approval-id is required for execution')
    out_dir = Path(out_dir)
    if out_dir.exists() and any(out_dir.iterdir()):
        raise FileExistsError(f'refusing to overwrite {out_dir}')
    if prompt_v2:
        prompt_path = PROMPT_V2
        expected_prompt_digest = EXPECTED_PROMPT_V2_DIGEST
    elif occurrence:
        prompt_path = OCCURRENCE_PROMPT
        expected_prompt_digest = EXPECTED_OCCURRENCE_PROMPT_DIGEST
    else:
        prompt_path = PROMPT
        expected_prompt_digest = EXPECTED_PROMPT_DIGEST
    prompt = prompt_path.read_text()
    schema = json.loads(SCHEMA.read_text())
    prompt_digest = _digest(prompt)
    schema_digest = _digest(SCHEMA.read_text())
    if prompt_digest != expected_prompt_digest:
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
    if prompt_v2:
        verify_v3_approval(
            Path(approval_file) if approval_file else Path(PROMPT_V2_APPROVAL_RECORD),
            prompt_digest, schema_digest, canonical_digest, gold['datasetDigest'])
    try:
        assert_input_cap(prompt, PROBE_TEXT)
        assert_input_cap(prompt, canonical)
    except ProtocolError as error:
        out_dir.mkdir(parents=True, exist_ok=True)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, [], 0.0, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, [], f'input cap failed: {error}')
    estimate = precall_estimate()
    if estimate * MAX_CALLS > MAX_SPEND_USD:
        raise ValueError('pre-call estimate exceeds spend cap')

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
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, 0.0, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'probe provider error: {error}')
    probe_raw = out_dir / 'provider-call-01-probe.json'
    probe_raw.write_text(json.dumps(data, indent=2, sort_keys=True) + '\n')
    input_tokens, output_tokens, cost, reasoning_tokens = _usage_and_cost(data)
    total_cost += cost
    if input_tokens > INPUT_CAP or output_tokens > OUTPUT_CAP or total_cost > MAX_SPEND_USD:
        record = {'callId': 'probe-01', 'error': 'token or spend cap exceeded',
                  'timestamp': _utc_now(), 'inputTokens': input_tokens,
                  'outputTokens': output_tokens, 'reasoningTokens': reasoning_tokens,
                  'costUsd': cost}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'probe cap exceeded')
    record = {'callId': 'probe-01', 'requestId': data.get('id', ''), 'httpStatus': status,
              'model': data.get('model', MODEL), 'latencyS': latency,
              'inputTokens': input_tokens, 'outputTokens': output_tokens,
              'reasoningTokens': reasoning_tokens, 'costUsd': cost,
              'rawResponse': probe_raw.name, 'timestamp': _utc_now()}
    calls.append(record)
    try:
        text, finish, reasoning_items = _output_text(data)
        record['finishStatus'] = finish
        record['reasoningItems'] = reasoning_items
        if finish == 'incomplete':
            raise ProtocolError('truncated/incomplete probe response')
        parse_context_result(text, PROBE_CHUNK_ID)
        record['structuredOutputValid'] = True
    except ProtocolError as error:
        record['error'] = str(error)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'probe failed: {error}')

    if total_cost + precall_estimate() > MAX_SPEND_USD:
        record = {'callId': 'extraction-02', 'error': 'pre-call spend estimate exceeds cap',
                  'timestamp': _utc_now(), 'inputTokens': 0, 'outputTokens': 0,
                  'reasoningTokens': 0, 'costUsd': 0.0}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'pre-call spend estimate exceeds cap')
    extraction_payload = build_payload(prompt, schema, CHUNK_ID, canonical)
    try:
        status, data, headers, latency = _post(extraction_payload, key)
    except ProviderError as error:
        record = {'callId': 'extraction-02', 'error': str(error), 'timestamp': _utc_now(),
                  'inputTokens': 0, 'outputTokens': 0, 'reasoningTokens': 0, 'costUsd': 0.0}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'extraction provider error: {error}')
    extraction_raw = out_dir / 'provider-call-02-extraction.json'
    extraction_raw.write_text(json.dumps(data, indent=2, sort_keys=True) + '\n')
    input_tokens, output_tokens, cost, reasoning_tokens = _usage_and_cost(data)
    total_cost += cost
    if input_tokens > INPUT_CAP or output_tokens > OUTPUT_CAP or total_cost > MAX_SPEND_USD:
        record = {'callId': 'extraction-02', 'error': 'token or spend cap exceeded',
                  'timestamp': _utc_now(), 'inputTokens': input_tokens,
                  'outputTokens': output_tokens, 'reasoningTokens': reasoning_tokens,
                  'costUsd': cost}
        calls.append(record)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, 'extraction cap exceeded')
    record = {'callId': 'extraction-02', 'requestId': data.get('id', ''), 'httpStatus': status,
              'model': data.get('model', MODEL), 'latencyS': latency,
              'inputTokens': input_tokens, 'outputTokens': output_tokens,
              'reasoningTokens': reasoning_tokens, 'costUsd': cost,
              'rawResponse': extraction_raw.name, 'timestamp': _utc_now()}
    calls.append(record)
    try:
        text, finish, reasoning_items = _output_text(data)
        record['finishStatus'] = finish
        record['reasoningItems'] = reasoning_items
        result = parse_context_result(text, CHUNK_ID)
        record['structuredOutputValid'] = True
    except ProtocolError as error:
        record['error'] = str(error)
        manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                             extraction_generation, calls, total_cost, 'BLOCKED', canonical_digest)
        return _blocked(out_dir, manifest, calls, f'extraction failed: {error}')

    candidates, evaluated, binder_summary = _bind_and_evaluate(
        gold, canonical, result, extraction_generation)
    assert_generation_identity(RUN_ID, extraction_generation,
                               [c.evidence['extractionGeneration'] for c in candidates])
    evaluated['binder'] = binder_summary
    manifest = _manifest(gold, validation, prompt_digest, schema_digest, approval_id,
                         extraction_generation, calls, total_cost, evaluated['outcome'],
                         canonical_digest)
    _write_artifacts(out_dir, manifest,
                     [{'candidateId': c.candidate_id, 'track': 'LEXICAL',
                       'surface': c.surface, 'proposedType': c.proposed_type,
                       'span': [c.document_span.start, c.document_span.end],
                       'evidence': c.evidence} for c in candidates], evaluated)
    postflight = {'status': 'COMPLETE', 'provider': PROVIDER, 'model': MODEL,
                  'api': 'responses', 'callsUsed': len(calls), 'callCap': MAX_CALLS,
                  'spendCapUsd': MAX_SPEND_USD, 'estimatedSpendUsd': total_cost,
                  'calls': calls, 'binder': binder_summary,
                  'evaluation': {'outcome': evaluated['outcome'], 'metrics': evaluated['metrics']},
                  'timestamp': _utc_now()}
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    report = [
        '# GPT-6 Luna Contextual Experiment', '', f"**Status:** {evaluated['outcome']}",
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f'**Provider/model:** `{PROVIDER}` / `{MODEL}` ({MODEL_ID})',
        f'**API:** Responses (`{BASE_URL}`)',
        f'**Calls:** {len(calls)} / {MAX_CALLS}',
        f'**Estimated spend:** ${total_cost:.6f} / ${MAX_SPEND_USD:.2f}', '',
        '## Evidence binding', '',
        f"- Mentions: {binder_summary['mentions']}",
        f"- Resolved: {binder_summary['resolved']}",
        f"- Ambiguous: {binder_summary['ambiguous']}",
        f"- Quote not found: {binder_summary['quoteNotFound']}",
        f"- Text not in quote: {binder_summary['textNotInQuote']}",
        f"- Evidence resolution rate: {binder_summary['evidenceResolutionRate']:.3f}", '',
        '## Semantic evaluation', '',
        f"- Outcome: `{evaluated['outcome']}`",
        f"- Exact span+type matches: {evaluated['metrics']['exactSpanTypeMatches']}",
        f"- Exact span wrong type: {evaluated['metrics']['exactSpanWrongType']}",
        f"- Gold lexical positives: {evaluated['metrics']['goldLexicalOccurrences']}",
        f"- Unmatched gold positives: {max(0, evaluated['metrics']['goldLexicalOccurrences'] - evaluated['metrics']['exactSpanTypeMatches'])}",
        f"- Evidence invalid: {evaluated['metrics']['evidenceInvalid']}",
        f"- Duplicates: {evaluated['metrics']['duplicates']}",
        '', 'Structured output was schema-requested via Responses `text.format`; response validation does not prove provider-constrained generation.',
        '', 'No fallback, retry, additional call, GPU, K8S, V6-A/V6-B, or Gold mutation occurred.',
    ]
    (out_dir / 'report.md').write_text('\n'.join(report) + '\n')
    _write_checksums(out_dir)
    return postflight


def finalize_existing(out_dir: Path, approval_id: str) -> dict:
    raise NotImplementedError('finalize-from-raw not implemented for Luna yet')


def main(argv=None):
    parser = argparse.ArgumentParser(description='GPT-6 Luna contextual experiment (offline by default)')
    parser.add_argument('--out', type=Path, default=DEFAULT_OUT)
    parser.add_argument('--approval-id')
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--occurrence', action='store_true')
    parser.add_argument('--prompt-v2', action='store_true')
    parser.add_argument('--approval-file', type=Path)
    parser.add_argument('--finalize-raw', action='store_true')
    args = parser.parse_args(argv)
    if args.finalize_raw:
        print(json.dumps(finalize_existing(args.out, args.approval_id or ''), indent=2))
        return 0
    if not args.execute:
        print(json.dumps({'mode': 'offline', 'providerCalls': 0,
                          'preCallEstimateUsd': precall_estimate(), 'maxCalls': MAX_CALLS,
                          'message': 'No provider call made.'}, indent=2))
        return 0
    print(json.dumps(run(args.out, args.approval_id or '',
                         occurrence=args.occurrence or args.prompt_v2,
                         prompt_v2=args.prompt_v2,
                         approval_file=args.approval_file), indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
