---
title: "Historical GPU-5 / GPU-7 model and provider evidence audit"
status: "research audit — read-only"
issue: "synanton/platform#1010"
parent: "synanton/platform#1007"
last_reviewed: "2026-11-29"
---

# Historical GPU-5 / GPU-7 evidence audit

**Scope:** reconcile completed GPU-5 and GPU-7 model/provider evidence so later work reuses valid historical facts without treating dated smoke tests as current quality results.

**Audit date:** 2026-11-29. **No execution occurred:** no model was loaded, no inference or provider call was made, no benchmark was rerun, no K8S operation was performed, and no spend was incurred. Historical spend figures below are quoted from the original records; they are not new spend.

Numeric values are reproduced from the cited sources. F1 values are the historical evaluator's **entity-overlap F1** unless marked exact.

## 1. Bottom line

- The Qwen3-4B result is a real 2026-11-08 five-document frozen-gold result: **entity F1 0.618, relationship F1 0.078** in the Java adapter. It is a smoke-scale historical baseline, not a current quality benchmark and not Gold v2.
- The vLLM structured-output finding is a **backend/API compatibility** result: on vLLM 0.29.0, `structured_outputs.grammar` enforced JSONL while legacy `guided_*` fields were accepted but ignored. The probe used Qwen3-8B-FP8, not Qwen3-4B. No controlled prompt-only vs grammar-enforced latency A/B was run.
- The GPU-7 **15/15** and **20/20** counts are not two versions of the same OpenCode check. **15/15 is the OpenCode arm; 20/20 is the OpenRouter free arm.** Both are dated 2026-09-25. The OpenRouter 20/20 includes three embedding arms and the benchmark principal; those checks are skipped on OpenCode because OpenCode exposed no embeddings/rerank endpoints (404 at that time).
- OpenCode's missing embeddings/rerank and OpenRouter's Cloudflare 403 are **dated provider observations**, not permanent capability claims.
- The Qwen3-4B configuration, prompt, gold, evaluator commit, and parsed predictions are recoverable. Exact model revision/tokenizer digest, vLLM image digest for that run, raw HTTP completions, request IDs, latency, and VRAM are missing.
- The GPU-7 live-check counts are documented, but raw `gpu7-check` stdout transcripts are not committed. The exact historical run times are inferred from commit metadata; the raw artifacts remain unresolved.

## 2. Evidence table

| ID | Category | Numeric result / claim | Date | Source | Configuration / identity | Reproducibility and limitations | Reuse recommendation |
|---|---|---|---|---|---|---|---|
| **E1** | GPU-5 quality | Entity F1 **0.618** (P 0.636 / R 0.600, overlap); exact entity F1 0.515; relationship F1 **0.078** (P 0.091 / R 0.068); type accuracy 0.697; 66 mentions / 33 relations vs gold 70 / 44. Python harness: entity 0.618, relationship 0.076. | Run/evidence **2026-11-08**; PR merged 2026-11-08T16:39:17Z | [gpu-runtime PR #27](https://github.com/synanton/gpu-runtime/pull/27), [extraction workload](https://github.com/synanton/gpu-runtime/blob/main/deployments/homelab/blueprints/vllm/extraction-llm.yaml), [baseline report](https://github.com/synanton/platform/blob/main/docs/research/extraction-baseline-report.md), [ADR-022](https://github.com/synanton/platform/blob/main/docs/architecture/decisions/adr-022-extraction-engine-architecture.md), [result JSON](https://github.com/synanton/platform/blob/main/evaluation/java-llm-baseline-result.json) | node3, Qwen3-4B-Instruct-2507 hostPath; vLLM `vllm-openai:v0.29.0`; `--max-model-len 8192`; 1 GPU; GPU util 0.85; `--max-num-seqs 4`; temperature 0; max_tokens 2048. Frozen ADR-022 5-doc gold. | **Partial.** Config, prompt, gold, evaluator commit, parsed predictions, and scores are stored. Model revision/tokenizer digest, run-time image digest, GPU UUID, raw HTTP completions, latency, and VRAM are not recorded. | Use as a **configuration reference and historical regression baseline only**. Do not cite 0.618/0.078 as current quality, do not relabel as Gold v2, and do not rerun against the frozen ADR-022 gold. |
| **E2** | GPU-5 API compatibility | `structured_outputs.grammar` enforced two newline-delimited objects; `structured_outputs.regex` produced concatenated objects without newline; `guided_json`, `guided_regex`, `guided_grammar` returned HTTP 200 but were **ignored**; `response_format` is single-object only. No controlled latency A/B. | **2026-11-22** | [gpu-runtime issue #30](https://github.com/synanton/gpu-runtime/issues/30), [T9 write-up](https://github.com/synanton/platform/blob/main/spike/ogce-jsonl/T9-writeup.md), [results](https://github.com/synanton/platform/blob/main/spike/ogce-jsonl/results/results.json), [raw responses](https://github.com/synanton/platform/blob/main/spike/ogce-jsonl/results/raw_responses.jsonl) | node2 RTX 4060 Ti 16 GB UUID `GPU-a004ce09-…`; **Qwen3-8B-FP8** revision `220b46e3…`; vLLM 0.29.0; PyTorch 2.13.0+cu130; CUDA UMD 13.4. | **High for the contract probe:** scripts, fixtures, raw responses, model revision, and GPU evidence are committed. **Missing:** controlled prompt-only vs grammar A/B; comparable latency; target 4B model. | Use the **parameter-name and JSONL-grammar rule** as a dated backend finding. Re-verify on the target model/runtime and measure latency and semantic effect freshly. |
| **E3** | GPU-7 API compatibility / live smoke | OpenCode arm **15/15 passed**; estimated spend **$0.000063**, cost ledger `$0.0000627`. | **2026-09-25** (commit 19:47 +03:00 / 16:47Z) | [gpu7-check README](https://github.com/synanton/gpu-runtime/blob/main/tools/gpu7-check/README.md), [gpu7_check.py](https://github.com/synanton/gpu-runtime/blob/main/tools/gpu7-check/gpu7_check.py), [commit db6e860](https://github.com/synanton/gpu-runtime/commit/db6e860), [GPU-7 plan](https://github.com/synanton/gpu-runtime/blob/main/deployments/external/gpu-7-implementation-plan.md) | Provider `opencode`; chat `qwen3.8-flash` (fallback `glm-5.3-flash`); Responses `gpt-6-luna`; no embeddings/rerank. Checks: discovery, chat, streaming, Responses, tenant denial, capability gap, spend. | **Documented count, partial reproducibility.** Count can be reconstructed from current code; no raw stdout transcript is committed. Spend is estimated from token usage × catalog prices because OpenCode has no usage API. | Historical **API-compatibility smoke evidence**, not current availability or quality. Refresh the live catalog and rerun before selecting any OpenCode model. |
| **E4** | GPU-7 API compatibility / live smoke | OpenRouter free arm **20/20 passed**; **no new spend** in the run. Includes three embedding arms and the `synanton-benchmark` principal. | **2026-09-25** (commit 13:33 +03:00 / 10:33Z) | [commit 3bf36bb](https://github.com/synanton/gpu-runtime/commit/3bf36bb), [gpu7-check README](https://github.com/synanton/gpu-runtime/blob/main/tools/gpu7-check/README.md), [GPU-7 plan](https://github.com/synanton/gpu-runtime/blob/main/deployments/external/gpu-7-implementation-plan.md) | Provider `openai` (OpenRouter); free chat/Responses/embedding models; benchmark principal limited to `rb-*` tenants. | **Documented count, partial reproducibility.** No raw stdout transcript committed. Later on the same date the OpenRouter arm was recorded unreachable from the test network. | Historical **API/embedding acceptance evidence only**. Do not treat 20/20 as current OpenRouter reachability or as an OpenCode result. |
| **E5** | GPU-7 provider capability | OpenCode exposed **no `/v1/embeddings` or `/v1/rerank`** endpoints: HTTP **404**; EMBED and benchmark-principal checks were skipped. | **2026-09-25** | [GPU-7 plan §3a](https://github.com/synanton/gpu-runtime/blob/main/deployments/external/gpu-7-implementation-plan.md), [gpu7-check README](https://github.com/synanton/gpu-runtime/blob/main/tools/gpu7-check/README.md), [commit db6e860](https://github.com/synanton/gpu-runtime/commit/db6e860) | OpenCode Zen OpenAI-compatible arm. | Dated observation only; no permanent capability statement. No retained HTTP transcript beyond the commit/docs. | Keep embeddings/rerank out of scope for OpenCode **until freshly demonstrated**. |
| **E6** | GPU-7 provider reachability | OpenRouter returned Cloudflare **403 “Access denied by security policy”** from the recorded test network; it was unreachable from 2026-09-25. | **2026-09-25** | [GPU-7 plan §3a](https://github.com/synanton/gpu-runtime/blob/main/deployments/external/gpu-7-implementation-plan.md), [commit db6e860](https://github.com/synanton/gpu-runtime/commit/db6e860), [README](https://github.com/synanton/gpu-runtime/blob/main/README.md) | OpenRouter free arm. | Dated network/provider observation, not proof of global unavailability. No retained request/response transcript. | Do **not** use OpenRouter as an implicit fallback. Re-probe before any claim that it is available or unavailable. |
| **E7** | GPU-5 resource feasibility | node1 GTX 1650 4 GB; node2 RTX 4060 Ti 16 GB, ~16,365 MiB free; node3 RTX 5060 Ti 16 GB, 12,973 MiB used / 3,338 MiB free; production vLLM extraction used 12,952 MiB. `nvidia.com/gpu=2` per worker is time-sliced logical capacity, not two physical GPUs. | **2026-11-25T05:32Z** | [B1 inventory](https://github.com/synanton/gpu-runtime/blob/b56435d/doc/acceptance/2026-11-25-gpu-inventory.md), [issue #32](https://github.com/synanton/gpu-runtime/issues/32), [PR #33](https://github.com/synanton/gpu-runtime/pull/33) | Read-only `nvidia-smi`/Kubernetes inventory after maintenance; driver 615.71.09; host CUDA 13.4; container CUDA not independently re-verified. | **Dated snapshot only.** Current occupancy may differ; no isolated test window was established; time-sliced slots are not evidence of free physical memory. | Use as a **preflight checklist and historical hardware profile**, not as current availability. Re-check physical UUID, free VRAM, and pod attribution before any run. |
| **E8** | GPU-5 smoke/acceptance | Selected cluster request paths passed: EMBED 166 ms, SYNTHESIZE 91 ms, stream 282 ms, RERANK 74 ms; local Envoy/JWT end-to-end **17/17**. | **2026-09-25** | [gpu-runtime README](https://github.com/synanton/gpu-runtime/blob/main/README.md), [GPU-5 implementation plan](https://github.com/synanton/gpu-runtime/blob/main/deployments/homelab/gpu-5-implementation-plan.md) | Gateway → Envoy (execution JWT) → node1 TEI, node2 reranker, node3 synthesis; principal `synanton-platform`. | **Historical selected-request smoke**, not full GPU-5 §24 acceptance, not a load baseline, and not current deployment verification. | Use as transport/routing regression context only. Revalidate the full acceptance suite and load baselines freshly. |

## 3. Detailed audits

### 3.1 Qwen3-4B-Instruct-2507 quality result

**What was measured.** The live Java `LlmExtractionAdapter` against `qwen3-extraction` (Qwen3-4B-Instruct-2507) on the frozen five-document ADR-022 gold:

| Metric | Java adapter | Python tuning harness |
|---|---:|---:|
| Entity precision (overlap) | 0.636 | 0.636 |
| Entity recall (overlap) | 0.600 | 0.600 |
| **Entity F1 (overlap)** | **0.618** | **0.618** |
| Entity F1 (exact) | 0.515 | 0.515 |
| Type accuracy | 0.697 | 0.717 |
| Relationship precision | 0.091 | 0.086 |
| Relationship recall | 0.068 | 0.068 |
| **Relationship F1** | **0.078** | **0.076** |
| Predicted mentions / relations | 66 / 33 | 66 / 35 |

The 0.076 vs 0.078 relationship difference is the adapter's stricter deduplication and honest `UNKNOWN` typing of synthetic endpoints, not a model rerun. Source: [baseline report](https://github.com/synanton/platform/blob/main/docs/research/extraction-baseline-report.md), [Java result](https://github.com/synanton/platform/blob/main/evaluation/java-llm-baseline-result.json), [Python result](https://github.com/synanton/platform/blob/main/evaluation/llm-baseline-result.json).

**Configuration.** `deployments/homelab/blueprints/vllm/extraction-llm.yaml` in [PR #27](https://github.com/synanton/gpu-runtime/pull/27): node3, one GPU, model hostPath `/mnt/local-fast/models/qwen3-4b-instruct-2507`, served name `qwen3-extraction`, image `local-registry:5000/vllm-openai:v0.29.0`, `--max-model-len 8192`, `--gpu-memory-utilization 0.85`, `--max-num-seqs 4`, temperature 0, max_tokens 2048. The 8K setting is the serving limit; extraction used sentence chunks of roughly ≤512 tokens, so the full 8K context was not exercised by the evaluator.

**Hardware profile.** PR #27 names node3 only. The later B1 inventory maps node3 to an RTX 5060 Ti 16 GB (`GPU-2270a494-7456-1a7a-a974-eb76d94b9b1c`), but that UUID is a **2026-11-25 inventory observation**, not a run-time record from 2026-11-08. Do not treat the later UUID or occupancy as contemporaneous proof for the PR #27 run.

**Fixture, gold, and evaluator identity.**

- Corpus: `evaluation/corpus/` five documents: `e650-live-dense-v2.txt`, `halcyon-7-directive.txt`, `skiena-sorting.txt`, `skiena-dynamic-programming.txt`, `skiena-tsp-parsing.txt`.
- Gold: `evaluation/gold/doc-1.json` … `doc-5.json`, **70 entity mentions / 44 relationships**. Manifest file: [MANIFEST.sha256](https://github.com/synanton/platform/blob/main/evaluation/gold/MANIFEST.sha256), file digest `a988e7440223a89e7aafab46f2a2a9bbac06d560d60221cf290aae6dcbdc0029`.
- Prompt: `evaluation/prompts/llm_extraction_system.txt`, SHA-256 `92ab28a86ce777e792dbe0177b3c9bc50e55bb388416aae8b464d20ed69cd382`. The Java adapter's `prompts/extraction-v1.txt` at commit [`6ba56c2c`](https://github.com/synanton/platform/commit/6ba56c2c) matched the tuning prompt. The current `extraction-v1.txt` was later changed by #718 on 2026-11-16, so the **historical prompt must be recovered from commit `6ba56c2c`**, not from current `main`.
- Evaluator: `evaluation/eval_extraction.py` at commit [`6ba56c2c`](https://github.com/synanton/platform/blob/6ba56c2c/evaluation/eval_extraction.py); no semantic version string is recorded. It computes exact and overlap entity matching, type accuracy, relationship P/R/F1, and evidence coverage. This is **not** the later layered V6-A/Gold v2 evaluator.
- Parsed predictions: [llm-predictions.json](https://github.com/synanton/platform/blob/main/evaluation/llm-predictions.json) and [java-llm-predictions.json](https://github.com/synanton/platform/blob/main/evaluation/java-llm-predictions.json). Raw HTTP completions are not preserved as a separate artifact.

**Reproducibility and limitations.** Partially reproducible: the configuration, prompt, gold, evaluator commit, parsed predictions, and aggregate scores are available. Missing or weak: exact model repository revision, tokenizer revision, weight checksums, image digest for this particular run, GPU UUID, request IDs, per-call latency, VRAM, and raw model text. The result is five documents / 70 mentions, with surface-form offset recovery and synthetic relation endpoints that can inflate recall. Relationship F1 is dominated by documents 1–2; the Skiena documents have near-zero relationship matches. The official canary record later (2026-11-16) records a vLLM image digest `sha256:082ca6f0…`, but PR #27 itself records only the tag; do not assume the historical run used that digest.

### 3.2 Structured-output finding (`structured_outputs.grammar` vs `guided_*`)

This is **API/contract compatibility evidence**, not extraction quality. The probe in [gpu-runtime #30](https://github.com/synanton/gpu-runtime/issues/30) came from the Platform OGCE spike and is documented in [T9](https://github.com/synanton/platform/blob/main/spike/ogce-jsonl/T9-writeup.md) with raw responses, variance, and fixtures.

Observed on vLLM 0.29.0 with **Qwen3-8B-FP8** on node2 RTX 4060 Ti:

| Parameter | Observed behavior |
|---|---|
| `response_format: json_object` | Single JSON object; enforced. |
| `response_format: json_schema` | Single JSON object; schema/value checks passed; enforced. |
| `response_format: json_schema` + `strict` | Same; enforced. |
| `guided_json` | HTTP 200, but **ignored**; output remained unconstrained JSONL. |
| `guided_regex` | HTTP 200, but **ignored**. |
| `guided_grammar` | HTTP 200, but **ignored**. |
| `structured_outputs.json` | Single JSON object; enforced. |
| `structured_outputs.regex` | Regex matched, but emitted concatenated objects with **no newline**; not sufficient for JSONL. |
| `structured_outputs.grammar` | Enforced. |
| `structured_outputs.grammar` with `root ::= line "\n" line` | **Two newline-delimited objects; enforced.** |

**Key rule:** use `structured_outputs.grammar` (or `.json` / `.regex`) by its actual name; the legacy `guided_*` fields are accepted but ignored on this build. `response_format` is single-object only and must not be described as JSONL support.

**No controlled latency A/B.** The reported per-probe latencies are not comparable because the output shapes and lengths differ (for example, the grammar probe emitted one object while the baseline emitted several lines). No prompt-only vs grammar-enforced randomized measurement was run. Do not quote a 5–25% latency estimate from this evidence. Reuse the parameter finding; re-measure latency and semantic effect on the target model and runtime.

### 3.3 GPU-7 OpenCode 15/15 vs the 20-check documentation

These are **different arms and different check sets**, not two generations of the same OpenCode run.

| Count | Arm | Date and source | What it covers |
|---|---|---|---|
| **20/20** | **OpenRouter free** (`openai` provider) | 2026-09-25, commit [`3bf36bb`](https://github.com/synanton/gpu-runtime/commit/3bf36bb) at 13:33 +03:00 (10:33Z) | Chat, streaming, Responses, **three EMBED models**, benchmark-principal allow/deny, no-spend check. |
| **15/15** | **OpenCode** (`opencode` provider) | 2026-09-25, commit [`db6e860`](https://github.com/synanton/gpu-runtime/commit/db6e860) at 19:47 +03:00 (16:47Z) | Chat, streaming, Responses, tenant denial, rerank capability gap, estimated-spend check. EMBED/benchmark checks skipped because OpenCode had no embeddings. |

The counts are consistent with what the current `gpu7_check.py` produces for each arm: the OpenCode path has no EMBED or benchmark-principal checks, while the OpenRouter path adds three embedding checks and two benchmark-principal checks. The “20” text is therefore **not a later replacement for 15/15**; it is the OpenRouter free-arm count. Current docs correctly retain both: `opencode.ai arm 15/15 (current)` and `OpenRouter free arm 20/20 (last run before OpenRouter became unreachable)`.

**Exact dates/artifacts.** The counts are dated by the commit messages and by README/plan status sections, both **2026-09-25**. The OpenRouter 20/20 commit message records `spend unchanged $0.00052275`; the OpenCode 15/15 commit records estimated `$0.000063` and ledger `$0.0000627`. No raw `gpu7-check` stdout log is committed. The exact wall-clock execution times, run IDs, and raw check transcript are therefore **unresolved**; the commit timestamps are the strongest available date evidence.

**At-the-time selector.** OpenCode chat was `qwen3.8-flash` with fallback `glm-5.3-flash`; Responses was `gpt-6-luna` (Responses-only); free-tier and `big-pickle` models were refused outside the OpenCode app (403 `FreeTierError`); `jev-1.13` returned 503. These are historical catalog facts, not current model availability.

### 3.4 Dated provider limitations

- **OpenCode embeddings/rerank:** no `/v1/embeddings` or `/v1/rerank`; HTTP 404 observed 2026-09-25. The live check skipped EMBED and benchmark-principal work on this arm. This is a dated observation, not a permanent statement about OpenCode.
- **OpenRouter reachability:** Cloudflare 403 “Access denied by security policy” from the recorded test network, observed 2026-09-25. This is a dated network/provider observation, not proof that OpenRouter is unavailable everywhere or permanently.
- Do not silently substitute OpenRouter for OpenCode, and do not assume the September 2026 model catalog or provider behavior is unchanged.

### 3.5 Adjacent later Platform GPU-7 evidence

The Platform GPU-7 2026-11-20 pilot is **separate** from the GPU Runtime 15/15 and 20/20 live checks. It reports structural JSON validity, not semantic quality: DeepSeek V4 Pro 5/5, GLM-5.3-Flash 4/5, DeepSeek V4.1 Flash 2/5, and several other/free models 0/5 or excluded after provider rate limiting. Raw per-model artifacts are under [`docs/acceptance/artifacts/gpu7-phase2-2026-11-20/`](https://github.com/synanton/platform/tree/main/docs/acceptance/artifacts/gpu7-phase2-2026-11-20), with the reconciliation in [`gpu7-pilot-reconciliation-2026-11-20.md`](https://github.com/synanton/platform/blob/main/docs/acceptance/gpu7-pilot-reconciliation-2026-11-20.md). This is a five-document structural pilot with provider/transport failures separately classified; it does not provide entity/relation F1 and must not be merged into the 15/20 counts.

## 4. Evidence classes

| Class | Evidence | What it can support | What it cannot support |
|---|---|---|---|
| **Quality benchmark** | E1 Qwen3-4B on frozen ADR-022 gold | Historical extraction-quality baseline and adapter/prompt comparison on that exact five-document gold. | Current quality, Gold v2, production acceptance, generalization beyond five documents. |
| **API compatibility** | E2 structured-output probe; E3/E4 live GPU-7 checks; E5 capability gaps | Dated backend parameter behavior, transport/API shape, model routing, capability detection. | Semantic quality, current catalog/availability, latency or cost claims unless separately measured. |
| **Smoke/acceptance** | E8 GPU-5 selected request paths and 17/17 local Envoy/JWT test; GPU-7 acceptance/smoke/package checks | Historical wiring, auth, routing, streaming, and packaging evidence. | Full GPU-5 §24 acceptance, load baselines, production readiness, current deployment state. |
| **Resource feasibility** | E7 B1 inventory; PR #27 deployment config | Dated GPU capacity/occupancy and configuration feasibility. | A free-GPU guarantee, benchmark throughput, or permission to allocate a time-sliced slot. |
| **Adjacent structural evidence** | Platform 2026-11-20 GPU-7 pilot | Structural JSON-validity and failure-mode observations on five documents. | Semantic F1, model ranking, or reconciliation of the 15/20 counts. |

## 5. Recoverable versus missing

| Artifact | Status | Notes |
|---|---|---|
| Qwen3-4B prompt | **Recoverable** | Historical prompt at commit [`6ba56c2c`](https://github.com/synanton/platform/commit/6ba56c2c); current `extraction-v1.txt` changed 2026-11-16 and must not be substituted silently. |
| Frozen corpus and gold | **Recoverable** | `evaluation/corpus/` and `evaluation/gold/doc-1..5.json`; manifest digest `a988e744…`; 70 mentions / 44 relationships. |
| Qwen3-4B parsed predictions | **Recoverable** | `evaluation/llm-predictions.json` and `evaluation/java-llm-predictions.json`. |
| Qwen3-4B raw HTTP completions | **Missing / not preserved** | Only parsed/normalized predictions are committed; no separate raw response transcript found. |
| Qwen3-4B evaluator version | **Partially recoverable** | Script at commit `6ba56c2c`; no semantic version. Later V6-A/Gold v2 evaluator is different. |
| Qwen3-4B model revision/tokenizer/checksums | **Missing** | PR #27 records the hostPath and model name, not an immutable HF revision, tokenizer revision, or weight checksum. |
| Qwen3-4B run-time image digest | **Missing in PR #27** | Only the `v0.29.0` tag is recorded; a later canary records an image digest, but that is not proof for the PR #27 run. |
| Qwen3-4B run-time latency/VRAM/UUID/request IDs | **Missing** | No per-call telemetry in the historical quality evidence. |
| Structured-output probe | **Recoverable** | Scripts, fixtures, raw responses, results, variance, model revision, and `nvidia-smi` are committed in the spike. |
| Controlled structured-output latency A/B | **Missing** | Never run; do not infer latency from the probe. |
| GPU-7 live-check code/config/docs | **Recoverable** | `tools/gpu7-check/`, provider config, `.env.example`, and dated READMEs/plans. |
| GPU-7 15/15 and 20/20 raw stdout | **Missing** | Counts are recorded in commit messages and status docs; exact run IDs, timestamps, and raw transcripts are not committed. |
| OpenCode/OpenRouter capability observations | **Partially recoverable** | Dated in commits/plans/README; no retained HTTP 404/403 transcript beyond those records. |
| GPU inventory | **Recoverable as a dated snapshot** | B1 inventory with commands, UUIDs, VRAM, and limitations; not a live guarantee. |
| Platform 2026-11-20 GPU-7 pilot | **Recoverable** | Raw per-model JSON and reconciliation report are committed; structural validity only, no semantic F1. |

## 6. What can serve as a reference, and what must be freshly measured

**Can serve as a reference**

- **PR #27** as a configuration template: Qwen3-4B-Instruct-2507 with vLLM 0.29.0, one GPU, 8K serving limit, and the documented extraction workload shape. Treat it as a starting point, not a validated current deployment.
- **ADR-022 frozen gold and the 2026-11-08 result** as a historical regression record and as the provenance of the 0.618/0.078 claim. Do not rerun or tune against that gold.
- **gpu-runtime #30** for the parameter-name rule (`structured_outputs.grammar`, not `guided_*`) and for the JSONL-vs-single-object distinction. Re-verify on the target backend.
- **gpu7-check and the 15/15 + 20/20 records** as historical API-compatibility/smoke evidence and as a reusable check harness. Reuse the harness, not the dated catalog assumptions.
- **B1 inventory** as a preflight template and historical resource-feasibility record. Reuse the checklist, not the occupancy snapshot.
- **Platform 2026-11-20 pilot** as structural/failure-mode evidence and as a provenance/immutability example.

**Must be freshly measured or freshly verified**

- Any **quality/F1** claim on new data: use a newly approved corpus, Gold v2/adjudicated labels, and the current layered evaluator. The historical 0.618/0.078 cannot be carried forward as a current result.
- Exact **model artifact revision, tokenizer revision, quantization, checksums, image digest, driver/CUDA, GPU UUID, node mapping, and free VRAM** for every new run.
- **Latency, throughput, tokens/s, VRAM, and cost.** None of these are established by PR #27, and the structured-output probe has no controlled A/B.
- **Structured-output semantic effect and latency** on the actual target model and vLLM build.
- **Current OpenCode catalog, pricing, availability, spend, and embeddings/rerank capability.** The 404 and Cloudflare 403 are dated observations, not permanent facts.
- **Current GPU-5 availability and isolated-window authorization.** A schedulable time-sliced slot is not a free physical GPU.
- **Current GPU-7 acceptance and provider routing** if the deployment package or provider configuration has changed.

## 7. Non-execution statement

This audit was read-only documentation and repository inspection. No model was loaded, no inference endpoint was called, no provider request was sent, no benchmark was executed, no K8S resource was touched, and no money was spent. Historical spend amounts in this report are quoted evidence only.
