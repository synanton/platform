# Model Execution Preflight — Gold v2 Revision 3

**Issue:** #1015 (parent #1007)
**Status:** `PREFLIGHT_ONLY` — no inference, GPU allocation, provider spend, or K8S operation is authorized.
**Authorization:** Separate owner decision required; see [`authorization-request.md`](authorization-request.md).
**Harness:** #1026 merge `d0e7e5dfb8c4905e4194e87a274680f9e367e1fa`.

## 1. Pinned evaluation inputs

| Field | Pin |
|---|---|
| Gold dataset | `revision3/gold-v2-adjudicated.json` |
| Gold digest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| Gold revision | `3`, `ADJUDICATED` |
| Candidate baseline digest | `sha256:bf79beb50b65897be876e386f778199826de882be45c8e8cde737524dca563f9` |
| Canonical text digest | `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |
| Prompt | `lexical-extraction-prompt-v1.txt` |
| Prompt digest | `sha256:8070c007c3e885e250353422393f3783e74ce718932121750980fc3a2e3fd515` |
| Output schema | `lexical-candidate.schema.json` |
| Schema digest | `sha256:a7c027544f0991a794b07601d33c9e5f6ae87e40ced9c743bf1fb8d534d37e74` |
| Evaluator | `layered-occurrence-v1` |
| Harness version | `gold-v2-replay-v2` |
| Replay scope | `LEXICAL_ONLY` for first model experiments |
| Structured-output gate | JSONL line schema above, UTF-16 half-open offsets, exact canonical surface |

Structural and metadata are not model targets in this preflight. Their revision-3
baseline remains deterministic; model runs are compared only on the lexical track.

## 2. Experiment separation

| ID | Profile | Model | Purpose | Spend cap | Status |
|---|---|---|---|---:|---|
| `E1-GPU5-Q17` | GPU-5 local | `Qwen/Qwen3-1.7B` | First new local lexical-quality experiment | $0 external | **Not authorized; blocked pending fresh device window** |
| `E2-GPU7-GLM53F` | GPU-7 hosted | `glm-5.3-flash` | First controlled hosted lexical-quality experiment | **$1.00 hard cap including retries** | **Conditional; needs authorization + capability probe** |

The current authorization request covers **GPU-7 only**. GPU-5 remains blocked and
is not authorized by this request. Approval or failure of GPU-7 does not authorize
GPU-5, and no GPU-7 model may substitute for GPU-5.

## 3. GPU-5 plan — `E1-GPU5-Q17` (not currently requested)

| Field | Value |
|---|---|
| Physical node | node2, RTX 4060 Ti 16 GB |
| GPU UUID | `GPU-a004ce09-4df3-3098-a6dc-1d11175ecf30` |
| Driver / CUDA UMD | `615.71.09` / `13.4` |
| Model | `Qwen/Qwen3-1.7B` |
| Revision | `70d244cc86ccca08cf5af4e1e306ecf908b1ad5e` |
| Format | BF16 safetensors |
| Runtime | vLLM `0.29.0` |
| Image manifest-list digest | `sha256:c2914767605584b6d8f45686b82de173ecc99e781897aa3d0a66dacd72c51ae1` |
| Image amd64 digest | `sha256:082ca6f035279109041ffd3fe0695cb568b29bc580b35c4f297a66a08b216c1b` |
| Context / concurrency | `--max-model-len 8192`, `--max-num-seqs 4` |
| GPU allocation envelope | `--gpu-memory-utilization 0.60` |
| Request cap | 1 extraction request |
| Sampling | temperature `0.0`, top_p `1.0`, seed `42`, max_tokens `4096` |
| Wall-clock cap | 30 minutes including load and cleanup |
| Run type | `SEMANTIC_QUALITY_LEXICAL` with a structured-output gate |
| Model fallback | **None**; stop on failure |
| Expected external spend | $0 |

### Preconditions

1. Fresh `nvidia-smi` check confirms the exact physical UUID, no production
   workload, and sufficient free VRAM for the approved envelope.
2. Image digest matches; tag-only references are rejected.
3. Model files are pinned to the revision and checksum-verified; no online
   download during the run.
4. Gateway, Envoy, and `synanton.gpu.v1` health checks pass.
5. Run directory does not exist; immutable write-once semantics apply.

Each failed precondition stops the run before model load.

## 4. GPU-7 plan — `E2-GPU7-GLM53F`

| Field | Value |
|---|---|
| Provider | `opencode` |
| Provider model ID | `glm-5.3-flash` |
| Catalog snapshot | 2026-11-29 |
| Catalog digest | `sha256:d6561776943ab2727c5c77bea1d5b69207ad8c87ad3a2f88d85a4ab235481332` |
| Catalog status | Listed, allowlisted, catalogued; chat-completions protocol |
| Catalog price in/out | $0.15 / $0.50 per million tokens |
| Context / max output | 1,000,000 / 131,072 tokens |
| Model revision | Provider-managed; pin catalog snapshot + provider model ID + request metadata |
| Request cap | 2 provider calls total: 1 structured-output compatibility probe + 1 extraction; any retry counts toward the two-call cap |
| Input cap | 4,000 tokens per request |
| Output cap | 4,096 tokens per request |
| Hard spend cap | **$1.00 total external spend, including retries**; expected below $0.01 |
| Wall-clock cap | 15 minutes |
| Run type | `STRUCTURED_OUTPUT_COMPATIBILITY` then `SEMANTIC_QUALITY_LEXICAL` |
| Model fallback | **None**; stop on failure |
| Scope cap | Lexical-only; no structural, metadata, relation, or broader extraction stage |

### Preconditions

1. Catalog/guard-only check confirms the exact provider model ID, positive input
   and output prices, and price not above the approved cap.
2. Provider key/tenant health check passes without printing credentials.
3. Run directory does not exist; immutable write-once semantics apply.
4. No fallback to `qwen3.8-flash`, free-tier models, or any other provider.
5. No additional provider calls, retries beyond the two-call cap, or broader
   extraction stages; the higher spend cap does not expand request scope.

The compatibility probe is not a semantic-quality result. If it fails, do not send
the extraction request and do not claim lexical quality.

## 5. Run separation and artifacts

| Experiment | Immutable directory |
|---|---|
| `E1-GPU5-Q17` | `evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu5-qwen3-1.7b-lexical-v1/` |
| `E2-GPU7-GLM53F` | `evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-glm-5.3-flash-lexical-v1/` |

Each run must contain:

- `raw-candidates.json` — unmodified model output normalized only to the candidate envelope.
- `evaluated-results.json` — lexical-only evaluation against the pinned Gold digest.
- `manifest.json` — profile, scope, model/provider identity, prompt/schema/corpus/evaluator/configuration digests, run caps, and artifact checksums.
- `SHA256SUMS`.
- `postflight.json` — device/provider identity, timestamps, request IDs, token usage, cost ledger, cleanup status.
- `report.md` — separate runtime, structured-output, and semantic-quality claims.

Never overwrite an existing run directory.

## 6. Stop conditions

Stop immediately, preserve partial evidence, and do not issue a third call or
broaden scope if any of the following occurs. A retry may consume one of the two
authorized calls only for a transient transport/provider failure; schema, budget,
device, or scope failures are terminal for this authorization.

- Model/revision, image digest, catalog price, allowlist, or provider identity drift.
- Physical GPU UUID mismatch, unexpected occupancy, or insufficient free VRAM.
- Gateway/Envoy/tenant health failure.
- Budget guard missing, cost cap exceeded, or token caps exceeded.
- HTTP/provider error, timeout, rate limit, or malformed response.
- Invalid JSONL, schema violation, invalid UTF-16 span, or surface mismatch.
- Any request beyond the cap.
- Cleanup failure or lingering GPU process.

No automatic model fallback is permitted.

## 7. Postflight and authorization boundary

Postflight must publish raw output, evaluated output, manifest, checksums, token
usage, cost ledger, device/provider evidence, and a report that keeps the following
claims separate:

- runtime/load success;
- structured-output compatibility;
- lexical occurrence recall, type accuracy, evidence validity, duplicates,
  ambiguity, and out-of-scope handling;
- spend and cleanup.

This preflight does not authorize execution. The current authorization request is
GPU-7 only. Execution requires explicit owner approval of
[`authorization-request.md`](authorization-request.md).
