---
title: "GPU-5 Candidate Matrix — 16 GB VRAM"
status: "planning only; nothing executed"
issue: "platform#1011"
parent: "platform#1007"
related: "gpu-runtime#27, gpu-runtime#30, gpu-runtime#32, gpu-runtime#35"
last_reviewed: "2026-11-29"
---

# GPU-5 Candidate Matrix — 16 GB VRAM

**Status:** `PLANNING_ONLY`. This document contains no test result. A candidate is
"tested" only when an actual, timestamped run record exists for the exact model
revision, image digest, GPU identity, and configuration listed here. Estimates
marked "expected" are planning envelopes, not measurements.

**Scope:** Define a small, technically justified GPU-5 candidate matrix for
physical 16 GB devices, reusing Qwen3-4B-Instruct-2507 as the historical
reference. No model download/load, GPU allocation, Kubernetes operation,
benchmark, or production change is authorized by this document.

---

## 1. Historical evidence and constraints

| Source | Evidence relevant to this matrix |
|---|---|
| [gpu-runtime#27](https://github.com/synanton/gpu-runtime/pull/27) | Qwen3-4B-Instruct-2507 vLLM extraction blueprint: node3, vLLM 0.29.0, 8k context, `--max-num-seqs 4`, one GPU, `/v1/chat/completions`. Dated live RAKG adapter result on frozen historical gold: entity F1 **0.618**, relationship F1 **0.078** (platform ADR-022). This is a feasibility baseline only; the frozen gold must not be reused for these experiments. |
| [gpu-runtime#30](https://github.com/synanton/gpu-runtime/issues/30) | On vLLM 0.29.0, `structured_outputs.grammar` enforced JSONL. Legacy `guided_json`, `guided_regex`, and `guided_grammar` returned HTTP 200 but were **ignored**. `structured_outputs.regex` could emit concatenated objects without a newline. No controlled prompt-only-vs-grammar latency A/B was run. |
| [gpu-runtime#32](https://github.com/synanton/gpu-runtime/issues/32) / PR #33 | Read-only inventory: one physical GPU per worker. Kubernetes `nvidia.com/gpu` slots are time-sliced logical capacity, not additional physical cards. node2 was physically idle; node3 was occupied by production vLLM. |
| [gpu-runtime#35](https://github.com/synanton/gpu-runtime/issues/35) | Planning/read-only coordination issue. It explicitly does not authorize model loading, benchmark execution, GPU allocation, provider spend, or production rollout. |
| [gpu-runtime#34](https://github.com/synanton/gpu-runtime/pull/34) | Lifecycle scripts fail closed when the GPU runtime is unhealthy and avoid stale-pod admission storms. Preserve these safeguards; do not bypass lifecycle scripts or manually scale production workloads. |
| Platform Qwen3-8B-FP8 evidence | Isolated Blackwell probe loaded 8.88 GiB of FP8 weights, with 2.68 GiB KV cache, 19,536 tokens, and 2.38× maximum concurrency at 8,192 context. This is compatibility evidence for the exact tested stack, not a production or quality result. |

### 1.1 The prior Qwen3-8B-FP8 allocation failure

**The prior Qwen3-8B-FP8 allocation failure was occupancy/resource pressure, not
a model-incompatibility finding.** At assessment time the only target-class
Blackwell GPU was occupied by production vLLM (12,952 MiB used, about 2,969 MiB
free), so the planned `--gpu-memory-utilization 0.90` allocation could not
reserve enough VRAM. A later isolated probe succeeded. Therefore 8B FP8 remains
optional and blocked only on a **separate memory-feasibility preflight**, not on
an architecture-compatibility verdict.

### 1.2 Defaults that bound the matrix

- One inference workload per physical GPU. Do not colocate two model workloads
  on one physical card.
- Physical 16 GB class only: node2 RTX 4060 Ti and node3 RTX 5060 Ti. node1
  (4 GB GTX 1650) is not eligible for any 4B/8B candidate.
- Route future tests through the GPU Runtime Gateway and `synanton.gpu.v1` over
  mTLS. No direct Platform-to-vLLM client.
- Use a small synthetic/public fixture. Do not use frozen ADR-022 gold, run-v5
  data, Gold v1, customer data, production data, or HOLDOUT.
- Record every run in an immutable per-configuration directory; never overwrite
  an earlier result.

---

## 2. Physical GPU-5 hardware vs rented/external GPU

| Node | Physical GPU | UUID | VRAM | Compute capability | Current planning status |
|---|---|---|---:|---:|---|
| node1 | GTX 1650 | `GPU-220d6936-c4de-75d7-463d-b5f64958f3b0` | 4,096 MiB | 7.5 | Too small for 4B/8B. Not a matrix target. |
| node2 | RTX 4060 Ti | `GPU-a004ce09-4df3-3098-a6dc-1d11175ecf30` | 16,380 MiB | 8.9 (Ada) | Physically idle at last inventory. Plausible 16 GB candidate, subject to fresh preflight. |
| node3 | RTX 5060 Ti | `GPU-2270a494-7456-1a7a-a974-eb76d94b9b1c` | 16,311 MiB | 12.0 (Blackwell) | Occupied by production vLLM at last inventory. Only the target class for FP8 evidence; any use requires an approved isolated window. |

- `nvidia.com/gpu` allocatable counts are time-sliced slots. **Two slots are not
  two physical GPUs.** Always verify the physical UUID, process attribution, and
  actual free memory immediately before a run.
- **Physical GPU-5** means the homelab nodes above, with their recorded UUIDs,
  driver/CUDA stack, and Gateway. A result is a GPU-5 result only for the exact
  physical device and profile tested.
- **Rented/external GPU VM** means any cloud or third-party GPU instance. It is
  not GPU-5, even if it has the same nominal VRAM. Its provider, region, GPU
  model/UUID, driver, CUDA, image digest, and isolation must be recorded
  separately; results are non-transferable without a separate profile decision.
- **GPU-7** is the external-provider profile (OpenCode/OpenRouter), not a local
  GPU. It must not be substituted for GPU-5 or used to fill a blocked local row.

---

## 3. Candidate matrix

The matrix is deliberately small: three core rows plus one optional row. All
core rows use the same Qwen3 family, chat template lineage, and Gateway path so
the comparison is about size/quantization, not a different runtime contract.

| ID | Role | Model repository | Revision | Tokenizer revision | Format | Target physical class | Max model len | Max seqs | `--gpu-memory-utilization` | Expected weights | Expected peak VRAM (envelope, unmeasured) | Status |
|---|---|---|---|---|---|---|---:|---:|---:|---:|---:|---|---|
| `G5-REF` | Historical reference | `Qwen/Qwen3-4B-Instruct-2507` | `cdbee75f17c01a7cc42f958dc650907174af0554` | same revision | BF16 safetensors | node2 or node3 16 GB | 8,192 | 4 | 0.85 | ~7.6 GB | 13.5–14.5 GiB | Historical configuration; not retested for #1011 |
| `G5-S` | Smaller 1B–3B instruct candidate | `Qwen/Qwen3-1.7B` | `70d244cc86ccca08cf5af4e1e306ecf908b1ad5e` | same revision | BF16 safetensors | node2 or node3 16 GB | 8,192 | 4 | 0.60 | ~4.1 GB | 8.5–9.8 GiB | Proposed; untested |
| `G5-Q4` | Quantized 4B-class candidate | `Qwen/Qwen3-4B-Instruct-2507-FP8` | `8591804019c8b22094c3b5b4454e0edc05dffc98` | same revision | FP8 E4M3 (`model.safetensors`; `quant_method=fp8`) | node3 Blackwell preferred; node2 Ada requires a separate FP8-on-Ada check | 8,192 | 4 | 0.85 | ~5.2 GB | 12.0–13.5 GiB | Proposed; untested |
| `G5-O8` | Optional 8B quantized | `Qwen/Qwen3-8B-FP8` | `220b46e3b2180893580a4454f21f22d3ebb187d3` | same revision | FP8 E4M3, block size 128 | node3 Blackwell only | 8,192 | 1–2 | 0.90 | ~8.9 GiB | 13.5–14.7 GiB only at ≤2 seqs / 8k; 4 seqs expected to exceed 16 GB | **Blocked** pending separate memory-feasibility preflight |

### 3.1 Why these candidates

- **`G5-REF`** is the only row with historical GPU-5 evidence and is therefore
  the anchor. Its revision is the current public Qwen revision used for the
  record; the local `/mnt/local-fast/models/qwen3-4b-instruct-2507` directory
  must be checksum-verified against this revision before any future run. If the
  local copy differs, it is not this configuration until re-pinned.
- **`G5-S`** is the smallest practical Qwen3 instruct candidate above the 1B
  lower bound. It shares the Qwen3 tokenizer/chat-template family, has no
  separate tokenizer repository, and fits with comfortable headroom at 8k
  context. Qwen3-0.6B was rejected as below the requested 1B–3B band; unrelated
  3B families were rejected because they would add tokenizer/template and
  runtime variables to a deliberately small matrix.
- **`G5-Q4`** is the official Qwen FP8 sibling of the reference. It preserves
  the same architecture and tokenizer while reducing weight footprint. The FP8
  path is already evidenced on Blackwell by the 8B FP8 probe, but the 4B FP8
  artifact itself is untested here. FP8 on Ada is not established by that
  evidence, so node2 is not the default target for this row.
- **`G5-O8`** is optional because the 16 GB headroom is thin once KV cache,
  activations, CUDA graphs, and runtime overhead are included. The historical
  isolated probe proves compatibility, not capacity at 8k × 4 concurrency: its
  own report observed only 2.38× maximum concurrency at 8,192 tokens. Keep it
  blocked until a separate preflight proves the intended context/concurrency.

### 3.2 Memory rationale

The physical cards expose 16,311–16,380 MiB, but the usable envelope is smaller
after driver/context overhead. `--gpu-memory-utilization` is an allocation
envelope, not a measured guarantee.

- Reference 4B BF16 weights are about 7.6 GB on disk; at 0.85 the engine may
  reserve roughly 13.5 GiB for weights plus KV cache. Historical idle after load
  was 13,689 MiB at 0.90; peak under representative load was never recorded.
- Qwen3-1.7B BF16 weights are about 4.1 GB; at 0.60 the envelope is about
  9.6 GiB, leaving substantial room for KV cache and runtime overhead.
- 4B FP8 weights are about 5.2 GB. The KV-cache pressure is similar to the 4B
  BF16 row because KV cache scales with context and concurrency, not weight
  precision. At 8k × 4, the expected combined footprint is roughly 12–13.5 GiB.
- 8B FP8 weights were observed at 8.88 GiB with 2.68 GiB of KV cache at
  8,192 tokens and 2.38× concurrency. Adding runtime overhead and four 8k
  sequences would exceed the 16 GB card; therefore 8B is not a default row.

---

## 4. Immutable runtime and configuration pins

### 4.1 Common runtime

| Field | Pin |
|---|---|
| Runtime | vLLM `0.29.0` |
| Image reference | `vllm/vllm-openai:v0.29.0` |
| Image manifest-list digest | `sha256:c2914767605584b6d8f45686b82de173ecc99e781897aa3d0a66dacd72c51ae1` |
| Image amd64 manifest digest | `sha256:082ca6f035279109041ffd3fe0695cb568b29bc580b35c4f297a66a08b216c1b` |
| Local mirror reference | `local-registry:5000/vllm-openai:v0.29.0` |
| Local mirror rule | At execution freeze, the local mirror must resolve to the same digest. A tag-only reference is not acceptable for a run. |
| PyTorch | `2.13.0+cu130` (as recorded by the historical vLLM 0.29.0 stack) |
| Container CUDA | `13.0` |
| Host NVIDIA driver | `615.71.09` (observed on node1/2/3) |
| Host CUDA UMD | `13.4` (as reported by `nvidia-smi`) |
| Platform path | GPU Runtime Gateway → Envoy → vLLM, gRPC `synanton.gpu.v1` over mTLS. No direct Platform-to-vLLM call. |
| Model storage | read-only `hostPath` from `/mnt/local-fast/models/<model>`, container path `/models` |
| Offline flags | `HF_HUB_OFFLINE=1`, `TRANSFORMERS_OFFLINE=1` |
| Context length | `--max-model-len 8192` for all core rows |
| Concurrency | `--max-num-seqs 4` for core rows; `1–2` for optional 8B |
| Gateway request concurrency | Smoke at 1; load check at up to 4. Never exceed the model's `--max-num-seqs`. |

Do not substitute a different vLLM, PyTorch, CUDA, or driver combination without
a new image digest and a fresh compatibility run. The historical evidence is
valid only for the exact stack above.

### 4.2 Per-model pins

| ID | HF repository | Revision | Tokenizer files (bundled at same revision) | Artifact format |
|---|---|---|---|---|
| `G5-REF` | `Qwen/Qwen3-4B-Instruct-2507` | `cdbee75f17c01a7cc42f958dc650907174af0554` | `tokenizer.json`, `tokenizer_config.json`, `vocab.json`, `merges.txt` | BF16 safetensors, 3 shards |
| `G5-S` | `Qwen/Qwen3-1.7B` | `70d244cc86ccca08cf5af4e1e306ecf908b1ad5e` | `tokenizer.json`, `tokenizer_config.json`, `vocab.json`, `merges.txt` | BF16 safetensors, 2 shards |
| `G5-Q4` | `Qwen/Qwen3-4B-Instruct-2507-FP8` | `8591804019c8b22094c3b5b4454e0edc05dffc98` | `tokenizer.json`, `tokenizer_config.json`, `vocab.json`, `merges.txt` | FP8 E4M3 safetensors, single file; `quant_method=fp8` |
| `G5-O8` | `Qwen/Qwen3-8B-FP8` | `220b46e3b2180893580a4454f21f22d3ebb187d3` | `tokenizer.json`, `tokenizer_config.json`, `vocab.json`, `merges.txt` | FP8 E4M3 safetensors, block size 128 |

### 4.3 Artifact checksum policy

1. Pin a full 40-character Hugging Face commit SHA. Never use `main`, a branch,
   or a floating tag for a run.
2. Download only with the pinned revision if a download is separately approved:
   `hf download <repo> --revision <sha> --local-dir <path>`. A mirror endpoint
   may be used for transport only; trust comes from the pinned revision and
   checksums, not the mirror.
3. Verify the model set with `hf cache verify` where available, and record a
   per-file SHA-256 manifest for weights, `config.json`,
   `generation_config.json`, `tokenizer.json`, `tokenizer_config.json`,
   `vocab.json`, `merges.txt`, and the safetensors index when present.
4. Fail closed on any missing file, checksum mismatch, or unexpected revision.
   Do not silently fall back to an existing on-disk copy.
5. Re-verify the local artifact immediately before the run. The model directory
   is read-only in the pod; no runtime download or mutation is permitted.
6. Pin the image digest and verify it, not just the image tag.
7. Record the fixture prompt digest, grammar/schema digest, and fixture digest
   in the same immutable run record.

---

## 5. Structured-output contract

### 5.1 Common mode

All core configurations use vLLM 0.29.0 **`structured_outputs.grammar`** with a
GBNF grammar that produces newline-delimited JSON objects. This is the only mode
evidenced to enforce JSONL shape on this stack.

The request body includes the parameter by its actual vLLM name:

```json
{
  "model": "<logical GPU-5 model id>",
  "messages": [{"role": "user", "content": "<fixture prompt>"}],
  "max_tokens": 256,
  "temperature": 0.0,
  "top_p": 1.0,
  "seed": 42,
  "structured_outputs": {
    "grammar": "<GBNF grammar>"
  }
}
```

For Qwen3-1.7B and, if ever enabled, Qwen3-8B-FP8, add
`"chat_template_kwargs": {"enable_thinking": false}` so the run measures
instruct-style extraction rather than a reasoning prefix. Qwen3-4B-Instruct-2507
does not use that thinking prefix.

### 5.2 vLLM 0.29.0 behavior to account for

Observed in [gpu-runtime#30](https://github.com/synanton/gpu-runtime/issues/30)
on the same 0.29.0 runtime:

| Request form | Observed behavior | Use in this matrix |
|---|---|---|
| `response_format: json_object` | Enforced single JSON object | Acceptable control only |
| `response_format: json_schema` | Enforced schema/value checks | Acceptable control only |
| `structured_outputs.json` | Enforced single JSON object | Not used for JSONL fixture |
| `structured_outputs.grammar` | Enforced, including a two-line JSONL grammar | **Common mode** |
| `structured_outputs.regex` | Regex matched but produced concatenated objects without a newline | Do not use for JSONL |
| `guided_json` | HTTP 200 but ignored | **Do not use** |
| `guided_regex` | HTTP 200 but ignored | **Do not use** |
| `guided_grammar` | HTTP 200 but ignored | **Do not use** |

Every run record must state the actual parameter name used. A future runtime
upgrade must re-test this behavior; the finding is version-specific.

---

## 6. Per-configuration smoke fixture

The same fixture is used for `G5-REF`, `G5-S`, `G5-Q4`, and (if unblocked)
`G5-O8`. It is synthetic and contains no customer, production, frozen-gold, or
HOLDOUT data.

**Fixture ID:** `GPU5_SMOKE_V1`

**Prompt SHA-256:** `9d3d2bf71920e4c3203c7eb3d38a2652aea41e2f6d6104c976994a119991c9de`

```text
Extract exactly two JSONL records from the text below. Each record has keys id, label, value. One record per line, no markdown fences, no extra text.
Text 1: Ada Lovelace worked in London in 1843.
Text 2: Grace Hopper joined the US Navy in 1943.
```

**Grammar SHA-256:** `5fc2a1797c8c7d9a06d75b8e749818c439bb0798d1694d3404fb247d6c50c81e`

```gbnf
root ::= record "\n" record
record ::= "{\"id\":\"" chars "\",\"label\":\"" chars "\",\"value\":\"" chars "\"}"
chars ::= [^"\\\n]*
```

**Fixture manifest SHA-256:** `454648588a6d025d2138010201e9cd71b420ef8f550fdb2faa00ce88be352223`

```text
GPU5_SMOKE_V1
PROMPT_SHA256=9d3d2bf71920e4c3203c7eb3d38a2652aea41e2f6d6104c976994a119991c9de
GRAMMAR_SHA256=5fc2a1797c8c7d9a06d75b8e749818c439bb0798d1694d3404fb247d6c50c81e
```

**Expected output shape:** exactly two LF-separated JSON objects, no markdown
fences, each with exactly the keys `id`, `label`, `value`. Example shape only
(values may vary):

```json
{"id":"1","label":"person","value":"Ada Lovelace"}
{"id":"2","label":"person","value":"Grace Hopper"}
```

### 6.1 Controls

- **Grammar control:** the same prompt with `structured_outputs.grammar` must
  produce two parseable JSONL records.
- **Legacy-parameter control:** send `guided_json` once and record that it is
  accepted but does not constrain output. This preserves the #30 finding; it is
  not a candidate configuration.
- **Context/error control:** send one oversized input that exceeds 8,192 tokens
  and record the Gateway/backend error. Do not retry with a larger context.
- **Cleanup control:** after the run, verify the probe is deleted and the GPU has
  returned to its pre-run baseline.

---

## 7. Operational measurements per configuration

Each configuration gets its own immutable run record. The same measurement
script and fixture are used for every row.

| Measurement | Method / record |
|---|---|
| Run identity | Run ID, config ID, UTC start/end, operator, approval reference, physical GPU UUID, node, model/logical ID |
| Pins | Model revision, tokenizer revision, quantization format, artifact per-file checksums, image digest, driver/CUDA/PyTorch/vLLM, prompt/grammar/fixture digests |
| Load time | Time from container start to vLLM `/health=200` and successful engine readiness; also record startup-probe duration and any kernel-autotune time |
| Peak VRAM | `nvidia-smi` sampled at a fixed interval (for example 1 s) during load, smoke, and concurrency checks; record max used and minimum free VRAM. Target free-VRAM floor ≥ 512 MiB. |
| Post-load idle VRAM | `nvidia-smi` after engine ready but before requests |
| Latency | Warm-up request excluded; then N requests (for example 20) at concurrency 1 and concurrency 4; record p50/p95/p99 and max; record `finish_reason` |
| Throughput | Requests/s, input tokens/s, output tokens/s over a fixed request count or fixed wall-clock window; state whether measured through the Gateway |
| Output validity | Exactly two JSONL lines; each line parses as JSON; keys exactly `id`, `label`, `value`; grammar conformance; no markdown; no trailing text |
| Usage | Model-reported prompt/completion/total tokens and any Gateway usage record |
| Errors | gRPC status/error reason, HTTP status, timeout, CUDA OOM, model-load failure, context-length rejection, grammar rejection, retries, and whether the error is deterministic |
| Cleanup/postflight | Probe namespace/pod deleted; GPU process absent; used VRAM returned to pre-run baseline within a documented tolerance; production workload restored and verified if a node3 window was used; no leaked credentials, services, or hostPath writes |

The run record must distinguish:

- **observed** values (from the actual run),
- **configured envelopes** (`--gpu-memory-utilization`, `--max-model-len`,
  `--max-num-seqs`), and
- **planning estimates** (the expected peak values in §3).

No F1, extraction-quality, or production-gate claim follows from these
measurements. This is an operational smoke/compatibility record, not a quality
benchmark.

---

## 8. Execution prerequisites

A future run may proceed only after all of the following are satisfied:

1. **Fresh read-only inventory:** verify physical GPU model, UUID, compute
   capability, total/used/free VRAM, host driver, CUDA, device-plugin health,
   node mapping, and current GPU pod/process attribution. Do not infer free
   physical memory from `nvidia.com/gpu` slots.
2. **Named authorization:** an owner approves the exact configuration, physical
   GPU, isolated window, expected outage, rollback owner, and cleanup owner.
   Approval must be separate from this planning document.
3. **Idle target device:** use a genuinely idle physical GPU. Do not stop,
   restart, scale, evict, or modify production vLLM/Synflux/device plugin for
   convenience. If node3 is required, the production-vLLM outage and restore
   must be explicitly approved and verified.
4. **Artifact preflight:** verify the pinned revision and per-file checksums.
   Model download is not authorized by #1011; if a new download is needed, it
   requires separate approval.
5. **Image preflight:** verify the local mirror resolves to the pinned digest;
   use a scoped image-pull credential, not a broad production secret, unless an
   exception is explicitly documented before execution.
6. **Isolation:** disposable namespace/workload, exactly one GPU allocation,
   no service/ingress, no production service account or data access, CPU/RAM
   limits, bounded active deadline, and explicit cleanup.
7. **Gateway path:** register only the logical model mapping needed for the run;
   execute through `synanton.gpu.v1` over mTLS with the approved principal. Do
   not call vLLM directly.
8. **Fixture freeze:** record prompt, grammar/schema, and fixture SHA-256 values
   before the first request. Confirm no frozen gold, run-v5, Gold v1, customer,
   production, or HOLDOUT input is used.
9. **One configuration at a time:** no cross-configuration batching, no
   simultaneous model loads on one physical GPU, no GPU-7 fallback.
10. **Postflight:** delete the probe, verify cleanup, restore/verify production
    if applicable, and write the immutable run record. Only then may the row be
    labeled "tested".

---

## 9. Authorization boundary

- [platform#1011](https://github.com/synanton/platform/issues/1011) and
  [gpu-runtime#35](https://github.com/synanton/gpu-runtime/issues/35) authorize
  **planning and read-only inspection only**.
- This document does **not** authorize model download, model load, GPU
  allocation, Kubernetes operation, benchmark execution, provider spend,
  production rollout, or changes to scoring, gold, ontology, prompts, or
  provider configuration.
- A cloud/rented GPU is not a GPU-5 result. Any such run needs its own profile,
  identity, approval, and immutable record.
- The prior Qwen3-8B-FP8 probe's `COMPATIBLE` classification applies only to the
  exact tested GPU UUID/architecture, artifact revision, driver, CUDA/PyTorch/
  vLLM versions, and launch settings. It is not a capacity, quality, or
  production-readiness result.
- No candidate in this document has been tested for #1011. The only historical
  GPU-5 result cited is the dated PR #27 feasibility baseline, which must not be
  reproduced against the frozen ADR-022 gold.

---

## 10. Decision summary

| Decision | Outcome |
|---|---|
| Historical reference | Keep Qwen3-4B-Instruct-2507 (`G5-REF`) |
| Smaller instruct candidate | Propose Qwen3-1.7B (`G5-S`) |
| Quantized 4B-class candidate | Propose Qwen3-4B-Instruct-2507-FP8 (`G5-Q4`), Blackwell preferred |
| 8B quantized | Optional `G5-O8`, blocked on separate memory-feasibility preflight; prior failure was occupancy, not incompatibility |
| Common structured output | vLLM 0.29.0 `structured_outputs.grammar`; legacy `guided_*` is ignored |
| Physical vs external | Physical GPU-5 nodes/UUIDs only; rented/external VM is a separate profile |
| Current test status | **Nothing tested under #1011; planning only** |

---

## References

- Platform: [#1011](https://github.com/synanton/platform/issues/1011),
  [#1007](https://github.com/synanton/platform/issues/1007).
- GPU Runtime: [PR #27](https://github.com/synanton/gpu-runtime/pull/27),
  [issue #30](https://github.com/synanton/gpu-runtime/issues/30),
  [issue #32](https://github.com/synanton/gpu-runtime/issues/32),
  [issue #35](https://github.com/synanton/gpu-runtime/issues/35),
  [PR #34](https://github.com/synanton/gpu-runtime/pull/34).
- GPU Runtime docs: `deployments/homelab/gpu-5-implementation-plan.md`,
  `doc/GPU-5 Local Models Setup.md`, `doc/acceptance/2026-11-25-gpu-inventory.md`.
- Platform evidence: `docs/acceptance/qwen3-8b-fp8-probe-preflight-2026-11-18.md`,
  `docs/acceptance/qwen3-8b-fp8-runtime-probe-2026-11-18.md`,
  `docs/acceptance/fp8-compatibility-review-2026-11-18.md`.
