#!/usr/bin/env python3
"""Authorized two-call GPU-7 OpenCode experiment against Gold v2 revision 3.

This is a controlled external-model run, not a benchmark suite. It makes exactly
one structured-output probe and, only if it passes, one lexical extraction call.
No retries, fallback, GPU allocation, or additional provider calls.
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

from manifest import validate_manifest  # noqa: E402
from gold_v2 import lexical_gold, lexical_inventory, load_gold_v2  # noqa: E402
from v6a_eval import Candidate, EvaluationMode, LexicalEvaluator, Span  # noqa: E402
from validate_gold_v2 import validate_dataset  # noqa: E402

GOLD = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/gold-v2-adjudicated.json'
CANONICAL = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt'
PROMPT = REPO / 'docs/research/external-models/preflight/lexical-extraction-prompt-v1.txt'
SCHEMA = REPO / 'docs/research/external-models/preflight/lexical-candidate.schema.json'
DEFAULT_OUT = REPO / 'evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-glm-5.3-flash-lexical-v1'
MODEL = 'glm-5.3-flash'
PROVIDER = 'opencode'
BASE_URL = os.environ.get('OPENCODE_BASE_URL', 'https://opencode.ai/zen/v1')
PROBE_TEXT = 'RPC is used by a node.'
MAX_CALLS = 2
MAX_SPEND_USD = 1.00
PRICE_IN_PER_M = 0.15
PRICE_OUT_PER_M = 0.50
EXPECTED_PROMPT_DIGEST = 'sha256:8070c007c3e885e250353422393f3783e74ce718932121750980fc3a2e3fd515'
EXPECTED_SCHEMA_DIGEST = 'sha256:a7c027544f0991a794b07601d33c9e5f6ae87e40ced9c743bf1fb8d534d37e74'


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


def _strip_fence(text: str) -> tuple[str, bool]:
    stripped = text.strip()
    if stripped.startswith('```'):
        lines = stripped.splitlines()
        if len(lines) >= 2 and lines[-1].strip() == '```':
            return '\n'.join(lines[1:-1]).strip(), True
    return text, False


def _validate_line(obj: dict) -> None:
    if not isinstance(obj, dict):
        raise ProtocolError('line is not an object')
    if set(obj) != {'surface', 'semanticType', 'start', 'end'}:
        raise ProtocolError(f"unexpected fields: {sorted(obj)}")
    if not isinstance(obj['surface'], str) or not obj['surface']:
        raise ProtocolError('surface must be a non-empty string')
    if obj['semanticType'] not in {'Concept', 'Algorithm'}:
        raise ProtocolError('semanticType must be Concept or Algorithm')
    for field in ('start', 'end'):
        if isinstance(obj[field], bool) or not isinstance(obj[field], int):
            raise ProtocolError(f'{field} must be an integer')
    if obj['start'] < 0 or obj['end'] <= obj['start']:
        raise ProtocolError('invalid half-open span')


def parse_jsonl(content: str) -> tuple[list[dict], bool]:
    text, fenced = _strip_fence(content)
    lines = [line for line in text.splitlines() if line.strip()]
    if not lines:
        raise ProtocolError('no JSONL lines')
    parsed = []
    for index, line in enumerate(lines, 1):
        try:
            obj = json.loads(line)
        except json.JSONDecodeError as error:
            raise ProtocolError(f'line {index}: invalid JSON: {error}') from error
        try:
            _validate_line(obj)
        except ProtocolError as error:
            raise ProtocolError(f'line {index}: {error}') from error
        parsed.append(obj)
    return parsed, fenced


def _api_key() -> str:
    key = os.environ.get('OPENCODE_API_KEY', '').strip()
    if not key:
        raise ProviderError('OPENCODE_API_KEY is not set')
    return key


def _post(payload: dict, key: str, timeout: int = 180) -> tuple[int, dict, dict, bytes, float]:
    url = BASE_URL.rstrip('/') + '/chat/completions'
    body = json.dumps(payload).encode('utf-8')
    request = urllib.request.Request(url, data=body, method='POST', headers={
        'Authorization': 'Bearer ' + key,
        'Content-Type': 'application/json',
        'User-Agent': 'synanton/1.0 (Synthesis & Semantics App)',
    })
    start = time.monotonic()
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            status = response.status
            headers = dict(response.headers)
            raw = response.read()
    except urllib.error.HTTPError as error:
        raw = error.read()
        status = error.code
        headers = dict(error.headers)
        latency = time.monotonic() - start
        raise ProviderError(f'HTTP {status}: {raw[:500].decode("utf-8", "replace")}',
                            status=status, headers=headers, raw=raw, latency=latency) from error
    except Exception as error:
        raise ProviderError(f'{type(error).__name__}: {error}',
                            latency=time.monotonic() - start) from error
    latency = time.monotonic() - start
    try:
        data = json.loads(raw)
    except json.JSONDecodeError as error:
        raise ProviderError(f'provider returned non-JSON: {raw[:500]!r}') from error
    return status, data, headers, raw, latency


def _content(data: dict) -> str:
    try:
        content = data['choices'][0]['message'].get('content')
    except (KeyError, IndexError, TypeError) as error:
        raise ProviderError('missing choices[0].message.content') from error
    if isinstance(content, list):
        content = ''.join(part.get('text', '') if isinstance(part, dict) else str(part)
                          for part in content)
    if not isinstance(content, str):
        raise ProviderError('content is not text')
    return content


def _usage_and_cost(data: dict) -> tuple[int, int, float]:
    usage = data.get('usage') or {}
    input_tokens = int(usage.get('prompt_tokens') or usage.get('input_tokens') or 0)
    output_tokens = int(usage.get('completion_tokens') or usage.get('output_tokens') or 0)
    reported = usage.get('cost')
    cost = float(reported) if reported is not None else (
        input_tokens * PRICE_IN_PER_M + output_tokens * PRICE_OUT_PER_M) / 1_000_000
    return input_tokens, output_tokens, cost


def _write_checksums(out_dir: Path) -> None:
    files = sorted(p for p in out_dir.rglob('*') if p.is_file() and p.name != 'SHA256SUMS')
    lines = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.relative_to(out_dir).as_posix()}"
             for p in files]
    (out_dir / 'SHA256SUMS').write_text('\n'.join(lines) + '\n')


def _candidates(lines: list[dict], canonical: str, source_version: str,
                canonical_digest: str, generation: str) -> list[Candidate]:
    candidates = []
    for index, item in enumerate(lines, 1):
        candidates.append(Candidate(
            candidate_id=f'glm53f-{index:04d}',
            surface=item['surface'],
            proposed_type=item['semanticType'],
            producer_track='lexical',
            document_span=Span(item['start'], item['end']),
            evidence={
                'sourceVersionId': source_version,
                'extractionGeneration': generation,
                'projectionDigest': canonical_digest,
            },
        ))
    return candidates


def _usage_fields(data: dict | None) -> tuple[int, int, float, int]:
    if not data:
        return 0, 0, 0.0, 0
    input_tokens, output_tokens, cost = _usage_and_cost(data)
    details = (data.get('usage') or {}).get('completion_tokens_details') or {}
    return input_tokens, output_tokens, cost, int(details.get('reasoning_tokens') or 0)


def _write_artifacts(out_dir: Path, manifest: dict, raw: list[dict], evaluated: dict) -> None:
    validate_manifest(manifest)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / 'raw-candidates.json').write_text(
        json.dumps(raw, indent=2, sort_keys=True) + '\n')
    (out_dir / 'evaluated-results.json').write_text(
        json.dumps(evaluated, indent=2, sort_keys=True) + '\n')
    (out_dir / 'manifest.json').write_text(
        json.dumps(manifest, indent=2, sort_keys=True) + '\n')


def _raw_candidates(candidates: list[Candidate]) -> list[dict]:
    return [{
        'candidateId': c.candidate_id,
        'track': 'LEXICAL',
        'surface': c.surface,
        'proposedType': c.proposed_type,
        'span': [c.document_span.start, c.document_span.end],
        'evidence': c.evidence,
    } for c in candidates]


def _blocked(out_dir: Path, manifest: dict, call_record: dict, reason: str,
             calls: list | None = None) -> dict:
    calls = calls if calls is not None else [call_record]
    evaluated = {'scope': 'LEXICAL_ONLY', 'outcome': 'BLOCKED', 'reason': reason,
                 'callsUsed': len(calls)}
    _write_artifacts(out_dir, manifest, [], evaluated)
    postflight = {
        'status': 'BLOCKED',
        'reason': reason,
        'provider': PROVIDER,
        'model': MODEL,
        'transport': 'direct-https',
        'callsUsed': len(calls),
        'callCap': MAX_CALLS,
        'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': sum(r.get('costUsd', 0.0) for r in calls),
        'calls': calls,
        'evaluation': {k: v for k, v in evaluated.items() if k != 'callsUsed'},
        'timestamp': _utc_now(),
    }
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    (out_dir / 'report.md').write_text(
        '# GPU-7 GLM-5.3-Flash Lexical Experiment\n\n'
        f'**Status:** BLOCKED\n\n**Reason:** {reason}\n\n'
        'No further provider calls were made. No evaluation was performed.\n'
        'No fallback, retry, additional provider call, or broader extraction stage occurred.\n')
    _write_checksums(out_dir)
    return postflight


def run(out_dir: Path) -> dict:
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
    gold = load_gold_v2(GOLD)
    validation = validate_dataset(gold)
    canonical = CANONICAL.read_text()
    canonical_digest = _digest(canonical)
    if canonical_digest != gold['source']['canonicalProjection']['digest']:
        raise ValueError('canonical digest mismatch')
    key = _api_key()
    generation = 'gpu7-glm-5.3-flash-20261129'

    started = _utc_now()
    call_records = []
    probe_payload = {
        'model': MODEL,
        'messages': [
            {'role': 'system', 'content': prompt},
            {'role': 'user', 'content': PROBE_TEXT},
        ],
        'temperature': 0,
        'max_tokens': 4096,
        'stream': False,
    }
    if len(call_records) >= MAX_CALLS:
        raise ProviderError('call cap reached')
    out_dir.mkdir(parents=True, exist_ok=True)
    probe_path = out_dir / 'provider-call-01-probe.json'
    data = None
    headers = {}
    raw = b''
    status = 0
    latency = 0.0
    try:
        status, data, headers, raw, latency = _post(probe_payload, key)
        probe_path.write_bytes(raw)
        input_tokens, output_tokens, cost = _usage_and_cost(data)
        content = _content(data)
    except ProviderError as error:
        if error.raw:
            raw = error.raw
            probe_path.write_bytes(raw)
        input_tokens, output_tokens, cost, reasoning_tokens = _usage_fields(data)
        record = {
            'callId': 'probe-01',
            'httpStatus': error.status or status,
            'error': str(error),
            'latencyS': error.latency or latency,
            'inputTokens': input_tokens,
            'outputTokens': output_tokens,
            'reasoningTokens': reasoning_tokens,
            'costUsd': cost,
            'rawResponse': probe_path.name if probe_path.exists() else '',
            'rawResponseDigest': ('sha256:' + hashlib.sha256(raw).hexdigest()) if raw else '',
            'timestamp': _utc_now(),
        }
        call_records.append(record)
        manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                                  schema_digest, call_records, 0.0, started, 'BLOCKED')
        return _blocked(out_dir, manifest, record, f'probe provider error: {error}',
                            calls=call_records)
    probe_record = {
        'callId': 'probe-01',
        'requestId': data.get('id') or headers.get('x-request-id', ''),
        'httpStatus': status,
        'model': data.get('model', MODEL),
        'latencyS': latency,
        'inputTokens': input_tokens,
        'outputTokens': output_tokens,
        'costUsd': cost,
        'rawResponse': probe_path.name,
        'rawResponseDigest': 'sha256:' + hashlib.sha256(raw).hexdigest(),
        'contentDigest': _digest(content),
        'timestamp': _utc_now(),
    }
    call_records.append(probe_record)
    try:
        parsed_probe, fenced = parse_jsonl(content)
        if not parsed_probe:
            raise ProtocolError('probe returned no candidates')
    except ProtocolError as error:
        manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                                  schema_digest, call_records, cost, started, 'BLOCKED')
        return _blocked(out_dir, manifest, probe_record, f'probe failed: {error}',
                            calls=call_records)
    probe_record['promptJsonlValid'] = True
    probe_record['fenced'] = fenced
    probe_record['lineCount'] = len(parsed_probe)

    extraction_payload = {
        'model': MODEL,
        'messages': [
            {'role': 'system', 'content': prompt},
            {'role': 'user', 'content': canonical},
        ],
        'temperature': 0,
        'max_tokens': 4096,
        'stream': False,
    }
    if len(call_records) >= MAX_CALLS:
        raise ProviderError('call cap reached')
    extraction_path = out_dir / 'provider-call-02-extraction.json'
    data = None
    headers = {}
    raw = b''
    status = 0
    latency = 0.0
    try:
        status, data, headers, raw, latency = _post(extraction_payload, key)
        extraction_path.write_bytes(raw)
        input_tokens, output_tokens, cost = _usage_and_cost(data)
        total_cost = sum(record['costUsd'] for record in call_records) + cost
        if total_cost > MAX_SPEND_USD:
            raise ProviderError(f'spend cap exceeded: {total_cost}')
        content = _content(data)
    except ProviderError as error:
        if error.raw:
            raw = error.raw
            extraction_path.write_bytes(raw)
        input_tokens, output_tokens, cost, reasoning_tokens = _usage_fields(data)
        record = {
            'callId': 'extraction-02',
            'httpStatus': error.status or status,
            'error': str(error),
            'latencyS': error.latency or latency,
            'inputTokens': input_tokens,
            'outputTokens': output_tokens,
            'reasoningTokens': reasoning_tokens,
            'costUsd': cost,
            'rawResponse': extraction_path.name if extraction_path.exists() else '',
            'rawResponseDigest': ('sha256:' + hashlib.sha256(raw).hexdigest()) if raw else '',
            'timestamp': _utc_now(),
        }
        call_records.append(record)
        total_cost = sum(r.get('costUsd', 0.0) for r in call_records)
        manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                                  schema_digest, call_records, total_cost, started, 'BLOCKED')
        return _blocked(out_dir, manifest, record, f'extraction provider error: {error}',
                            calls=call_records)
    extraction_record = {
        'callId': 'extraction-02',
        'requestId': data.get('id') or headers.get('x-request-id', ''),
        'httpStatus': status,
        'model': data.get('model', MODEL),
        'latencyS': latency,
        'inputTokens': input_tokens,
        'outputTokens': output_tokens,
        'reasoningTokens': int((data.get('usage') or {}).get(
            'completion_tokens_details', {}).get('reasoning_tokens') or 0),
        'costUsd': cost,
        'rawResponse': extraction_path.name,
        'rawResponseDigest': 'sha256:' + hashlib.sha256(raw).hexdigest(),
        'contentDigest': _digest(content),
        'timestamp': _utc_now(),
    }
    call_records.append(extraction_record)
    try:
        parsed_extraction, fenced = parse_jsonl(content)
    except ProtocolError as error:
        manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                                  schema_digest, call_records, total_cost, started, 'BLOCKED')
        return _blocked(out_dir, manifest, extraction_record,
                        f'extraction structured output invalid: {error}',
                        calls=call_records)
    extraction_record['schemaValid'] = True
    extraction_record['fenced'] = fenced
    extraction_record['lineCount'] = len(parsed_extraction)

    candidates = _candidates(parsed_extraction, canonical,
                             gold['source']['sourceVersion'], canonical_digest, generation)
    result = LexicalEvaluator().evaluate(
        lexical_gold(gold), candidates, canonical, gold['source']['sourceVersion'],
        lexical_inventory(gold), EvaluationMode.SELECTED_OCCURRENCE)
    evaluated = result.to_dict()
    baseline_exact = len(lexical_gold(gold)['mentions'])
    model_exact = evaluated['metrics']['exactSpanTypeMatches']
    evaluated['baselineComparison'] = {
        'seedInventoryExactMatches': baseline_exact,
        'modelExactMatches': model_exact,
        'delta': model_exact - baseline_exact,
        'improved': model_exact > baseline_exact,
        'note': 'The seed inventory is a deterministic 44/44 baseline by construction; this delta is not a like-for-like model comparison.',
    }
    manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                              schema_digest, call_records, total_cost, started, evaluated['outcome'])
    _write_artifacts(out_dir, manifest, _raw_candidates(candidates), evaluated)
    postflight = {
        'status': 'COMPLETE',
        'provider': PROVIDER,
        'model': MODEL,
        'transport': 'direct-https',
        'callsUsed': len(call_records),
        'callCap': MAX_CALLS,
        'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': total_cost,
        'calls': call_records,
        'evaluation': {
            'outcome': evaluated['outcome'],
            'metrics': evaluated['metrics'],
            'baselineComparison': evaluated['baselineComparison'],
        },
        'timestamp': _utc_now(),
    }
    (out_dir / 'postflight.json').write_text(json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    report = [
        '# GPU-7 GLM-5.3-Flash Lexical Experiment',
        '',
        '**Status:** COMPLETE',
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f"**Gold revision:** {gold['datasetRevision']} `{validation['datasetStatus']}`",
        f'**Provider/model:** `{PROVIDER}` / `{MODEL}`',
        f'**Calls:** {len(call_records)} / {MAX_CALLS}',
        f'**Estimated spend:** ${total_cost:.6f} / ${MAX_SPEND_USD:.2f}',
        '',
        '## Result',
        '',
        f"- Evaluation outcome: `{evaluated['outcome']}`",
        f"- Gold lexical positives: {baseline_exact}",
        f"- Exact span+type matches: {model_exact}",
        f"- Exact span recall: {evaluated['metrics']['exactSpanTypeRecall']:.3f}",
        f"- Type accuracy on exact span: {evaluated['metrics']['typeAccuracyOnExactSpan']:.3f}",
        f"- Evidence invalid: {evaluated['metrics']['evidenceInvalid']}",
        f"- Duplicates: {evaluated['metrics']['duplicates']}",
        f"- Out of scope: {evaluated['metrics']['outOfScope']}",
        f"- Ambiguous: {evaluated['metrics']['ambiguous']}",
        '',
        'The seed-inventory baseline is 44/44 by construction, so it is not a like-for-like model baseline. This is the first external-model lexical result on revision 3.',
        '',
        '## Boundaries',
        '',
        'No fallback, retry, additional provider call, GPU allocation, V6-A/V6-B execution, or Gold mutation occurred.',
    ]
    (out_dir / 'report.md').write_text('\n'.join(report) + '\n')
    _write_checksums(out_dir)
    return postflight


def _base_manifest(validation, gold, canonical_digest, prompt_digest, schema_digest,
                   call_records, cost, started, outcome) -> dict:
    return {
        'schemaVersion': 'model-experiment-manifest-v1',
        'runId': 'gpu7-glm-5.3-flash-rev3-lexical-v1',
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
            'evaluationScope': 'LEXICAL_ONLY', 'temperature': 0,
            'maxTokens': 4096, 'maxCalls': MAX_CALLS,
        }),
        'harnessVersion': 'gold-v2-replay-v2',
        'createdAt': started,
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
            'mode': 'PROMPT_JSONL',
            'enforced': False,
            'schemaDigest': schema_digest,
            'note': 'Prompt requests JSONL; no provider schema/grammar constraint was sent in this historical run.',
        },
        'producer': {
            'kind': 'EXTERNAL_MODEL',
            'provider': PROVIDER,
            'modelId': MODEL,
            'transport': 'direct-https',
            'modelRevision': 'catalog-2026-11-29',
        },
        'promptProvenance': {
            'kind': 'FILE',
            'path': 'docs/research/external-models/preflight/lexical-extraction-prompt-v1.txt',
            'digest': prompt_digest,
        },
        'schemaProvenance': {
            'kind': 'FILE',
            'path': 'docs/research/external-models/preflight/lexical-candidate.schema.json',
            'digest': schema_digest,
        },
        'goldDatasetId': validation['datasetId'],
        'goldDatasetRevision': gold['datasetRevision'],
        'goldDatasetStatus': validation['datasetStatus'],
        'goldDatasetDigest': gold['datasetDigest'],
        'budget': {
            'maxCalls': MAX_CALLS,
            'callsUsed': len(call_records),
            'inputCap': 4000,
            'outputCap': 4096,
            'maxSpendUsd': MAX_SPEND_USD,
            'estimatedSpendUsd': cost,
        },
        'providerCallCount': len(call_records),
        'requestIds': [record.get('requestId', '') for record in call_records],
        'outcome': outcome,
    }


def _record_from_raw(call_id: str, path: Path, data: dict) -> dict:
    usage = data.get('usage') or {}
    input_tokens = int(usage.get('prompt_tokens') or usage.get('input_tokens') or 0)
    output_tokens = int(usage.get('completion_tokens') or usage.get('output_tokens') or 0)
    cost = usage.get('cost')
    if cost is None:
        cost = (input_tokens * PRICE_IN_PER_M + output_tokens * PRICE_OUT_PER_M) / 1_000_000
    details = usage.get('completion_tokens_details') or {}
    content = None
    error = None
    try:
        content = _content(data)
    except ProviderError as exc:
        error = str(exc)
    timestamp = datetime.fromtimestamp(path.stat().st_mtime, timezone.utc) \
        .replace(microsecond=0).isoformat().replace('+00:00', 'Z')
    record = {
        'callId': call_id,
        'requestId': data.get('id', ''),
        'httpStatus': 200,
        'model': data.get('model', MODEL),
        'latencyS': None,
        'inputTokens': input_tokens,
        'outputTokens': output_tokens,
        'reasoningTokens': int(details.get('reasoning_tokens') or 0),
        'costUsd': float(cost),
        'rawResponse': path.name,
        'rawResponseDigest': 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest(),
        'contentDigest': _digest(content) if isinstance(content, str) else None,
        'timestamp': timestamp,
        'latencyNote': 'not persisted before finalization',
    }
    if error:
        record['error'] = error
    return record


def finalize_existing(out_dir: Path) -> dict:
    """Build an immutable blocked package from already-captured provider responses.

    Makes no provider calls. Used when a run ends after the two-call cap because
    the extraction response contains no text content.
    """
    out_dir = Path(out_dir)
    if not out_dir.is_dir():
        raise FileNotFoundError(out_dir)
    if (out_dir / 'manifest.json').exists():
        raise FileExistsError(f'run already has a manifest: {out_dir}')
    prompt = PROMPT.read_text()
    prompt_digest = _digest(prompt)
    schema_digest = _digest(SCHEMA.read_text())
    if prompt_digest != EXPECTED_PROMPT_DIGEST:
        raise ValueError(f'prompt digest mismatch: {prompt_digest}')
    if schema_digest != EXPECTED_SCHEMA_DIGEST:
        raise ValueError(f'schema digest mismatch: {schema_digest}')
    gold = load_gold_v2(GOLD)
    validation = validate_dataset(gold)
    canonical_digest = _digest(CANONICAL.read_text())
    if canonical_digest != gold['source']['canonicalProjection']['digest']:
        raise ValueError('canonical digest mismatch')
    probe_path = out_dir / 'provider-call-01-probe.json'
    extraction_path = out_dir / 'provider-call-02-extraction.json'
    probe_data = json.loads(probe_path.read_text())
    extraction_data = json.loads(extraction_path.read_text())
    probe_record = _record_from_raw('probe-01', probe_path, probe_data)
    extraction_record = _record_from_raw('extraction-02', extraction_path, extraction_data)
    call_records = [probe_record, extraction_record]
    total_cost = sum(record['costUsd'] for record in call_records)
    try:
        parsed_probe, fenced = parse_jsonl(_content(probe_data))
        probe_record.update({'promptJsonlValid': True, 'fenced': fenced,
                             'lineCount': len(parsed_probe)})
    except (ProviderError, ProtocolError) as error:
        probe_record.update({'promptJsonlValid': False, 'error': str(error)})
    reason = ('prompt-based JSONL conformance check passed, but the extraction response '
              'contained no text content: all 4096 completion tokens were reasoning tokens. '
              'No provider-enforced structured-output constraint was used. No lexical '
              'candidates were available for evaluation; no retry is permitted.')
    extraction_record['promptJsonlValid'] = False
    extraction_record['error'] = extraction_record.get(
        'error', 'content is not text; output cap exhausted by reasoning')
    started = min(record['timestamp'] for record in call_records)
    manifest = _base_manifest(validation, gold, canonical_digest, prompt_digest,
                              schema_digest, call_records, total_cost, started, 'BLOCKED')
    evaluated = {
        'scope': 'LEXICAL_ONLY',
        'outcome': 'BLOCKED',
        'reason': reason,
        'callsUsed': len(call_records),
        'probe': {'promptJsonlValid': probe_record.get('promptJsonlValid', False),
                  'lineCount': probe_record.get('lineCount', 0)},
        'structuredOutputMode': 'PROMPT_JSONL',
        'structuredOutputEnforced': False,
        'extraction': {'contentAvailable': False,
                       'outputTokens': extraction_record['outputTokens'],
                       'reasoningTokens': extraction_record['reasoningTokens']},
    }
    _write_artifacts(out_dir, manifest, [], evaluated)
    postflight = {
        'status': 'BLOCKED',
        'reason': reason,
        'provider': PROVIDER,
        'model': MODEL,
        'transport': 'direct-https',
        'callsUsed': len(call_records),
        'callCap': MAX_CALLS,
        'spendCapUsd': MAX_SPEND_USD,
        'estimatedSpendUsd': total_cost,
        'calls': call_records,
        'evaluation': evaluated,
        'finalizedFromRaw': True,
        'timestamp': _utc_now(),
    }
    (out_dir / 'postflight.json').write_text(
        json.dumps(postflight, indent=2, sort_keys=True) + '\n')
    report = [
        '# GPU-7 GLM-5.3-Flash Lexical Experiment',
        '',
        '**Status:** BLOCKED — no evaluable extraction output.',
        '',
        f"**Gold digest:** `{gold['datasetDigest']}`",
        f"**Gold revision:** {gold['datasetRevision']} `{validation['datasetStatus']}`",
        f'**Provider/model:** `{PROVIDER}` / `{MODEL}`',
        f'**Calls:** {len(call_records)} / {MAX_CALLS}',
        f'**Estimated spend:** ${total_cost:.6f} / ${MAX_SPEND_USD:.2f}',
        '',
        '## What happened',
        '',
        '1. The prompt-based JSONL conformance check passed: one valid JSONL line was returned.',
        '2. The request did not include a provider-enforced schema/grammar constraint.',
        '3. The lexical extraction call returned no `message.content`.',
        '4. All 4,096 completion tokens were reasoning tokens, so the authorized output cap was exhausted before any JSONL candidates were emitted.',
        '',
        '## Answer',
        '',
        'This run cannot establish that glm-5.3-flash improves lexical extraction on Gold v2 revision 3. No lexical candidates were produced, so no recall, type accuracy, or evidence-validity result exists.',
        '',
        'No retry, fallback, additional provider call, GPU allocation, V6-A/V6-B execution, or Gold mutation occurred. A future attempt would require a new authorization and a changed output strategy (for example disabling or budgeting reasoning separately).',
    ]
    (out_dir / 'report.md').write_text('\n'.join(report) + '\n')
    _write_checksums(out_dir)
    return postflight


def main(argv=None):
    parser = argparse.ArgumentParser(description='Run the authorized two-call GPU-7 experiment')
    parser.add_argument('--out', type=Path, default=DEFAULT_OUT)
    parser.add_argument('--finalize-raw', action='store_true')
    args = parser.parse_args(argv)
    result = finalize_existing(args.out) if args.finalize_raw else run(args.out)
    print(json.dumps(result, indent=2, sort_keys=True))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
