# GPU-7 OpenCode catalog and capability snapshot — 2026-11-29

- **Issue:** Platform #1012 (parent #1007)
- **Status:** Research snapshot and shortlist. Not an execution authorization, model
  approval, or production change.
- **Profile:** GPU-7 external-only (`dispatch.strategy: external`); OpenCode Zen arm
  (`provider id: opencode`), with the OpenRouter arm (`provider id: openai`) recorded
  only as historical context.
- **Dated snapshot:** [`snapshot-2026-11-29.md`](./snapshot-2026-11-29.md) — full
  live `/models` listing with model IDs, provider metadata, prices, limits, and
  allowlist state.

> **Bottom line.** The OpenCode model **list** was refreshed live on 2026-11-29 and
> the shipped cheap-model guard passed. Endpoint **capabilities** were **not**
> refreshed: that requires inference calls, which this task forbids. Chat,
> streaming, and Responses have historical Gateway evidence dated 2026-09-25.
> Embeddings and reranking are **unsupported** for planning until freshly verified.
> The historical OpenRouter 403 is a dated network observation, not a permanent
> capability.

---

## 1. What was done, and what was not

| Activity | Status | Notes |
|---|---|---|
| Read GPU-7 plan, `gpu7-check` guide/code, Gateway config, and platform acceptance evidence | Done | Repository inspection only |
| Live OpenCode **model-list** discovery | Done, 2026-11-29 | `GET https://opencode.ai/zen/v1/models`; 110 models returned |
| Cheap-model guard (`--guard-only`) | Passed, exit 0 | Catalog models are listed, allowlisted, priced, and ≤ $1/M |
| Chat / completion / Responses calls | **Not run** | Prohibited by the task and not needed for a catalog snapshot |
| Embedding / reranking calls | **Not run** | Prohibited; see §3 |
| `gpu7-check` live suite or `embed_probe.py` | **Not run** | They make inference calls; require separate authorization |
| Spend / budget mutations / cost-ledger rows | **None** | Model-list discovery is not metered |
| Credential/provider changes | **None** | Key read only from the existing git-ignored environment and never printed |
| K8S operations, commit, push | **None** | Out of scope |

**Snapshot status:** *model list refreshed; endpoint capabilities not refreshed.*
The full live listing is in [`snapshot-2026-11-29.md`](./snapshot-2026-11-29.md).

### Refresh availability and fallback

Credentials and model-list network access **were available** in this environment,
so the OpenCode listing was refreshed. An **endpoint-capability** refresh was not
available *by policy*: it requires inference, which this issue explicitly forbids.
Those capability rows below are therefore dated evidence, not current claims.

If a future run lacks `OPENCODE_API_KEY` (or network egress), `--guard-only` exits
before making a call. In that case mark the snapshot **NOT REFRESHED** and keep the
last dated evidence; do not invent current data. Exact command is in §10.

---

## 2. Dated catalog snapshot — Gateway-mapped OpenCode models

Provider identifier for this arm is **`opencode`**. The Gateway base URL is
`https://opencode.ai/zen/v1`; the live model metadata now advertises per-API base
URLs (for example `https://opencode.ai/inference/openai/v1`). Base-URL metadata is
not endpoint validation.

| Logical model ID | Provider | Provider model ID | Operation | Live list 2026-11-29 | Endpoint evidence | Context / max output | Live price in/out per M | Catalog price in/out per M | Allowlist | Status |
|---|---|---|---|---|---|---|---|---|---|---|
| `synanton-external-chat` (primary) | `opencode` | `qwen3.8-flash` | SYNTHESIZE, streaming | Listed | Chat + stream passed through Gateway 2026-09-25 (`gpu7-check` OpenCode arm 15/15); **not revalidated** | 1,000,000 / 131,072 | $0.15 / $0.47 | $0.15 / $0.50 | Allowlisted; catalogued | Registered primary. **Conditional:** live metadata recommends `messages`, not `chat-completions`; revalidate before relying on the current path |
| `synanton-external-chat` (fallback) | `opencode` | `glm-5.3-flash` | SYNTHESIZE, streaming | Listed | Chat + stream passed through Gateway 2026-09-25; **not revalidated** | 1,000,000 / 131,072 | $0.15 / $0.50 | $0.15 / $0.50 | Allowlisted; catalogued | Registered **explicit fallback**. Live metadata advertises `chat-completions` |
| `synanton-external-responses` | `opencode` | `gpt-6-luna` | RESPOND (Responses API) | Listed | Create/get/delete/stream passed through Gateway 2026-09-25; **not revalidated** | 1,050,000 / 128,000 | $0.10 / $0.50 | $0.10 / $0.50 | Allowlisted; catalogued | Registered Responses model |
| — (none) | `opencode` | — | EMBED | 12 embedding models listed | **No fresh probe** | See snapshot | See snapshot | Not catalogued | No OpenCode EMBED mapping | **Unsupported** for planning until freshly verified |
| — (none) | `opencode` | — | RERANK | No rerank model/API listed | Historical `capability_not_supported`; **no fresh probe** | — | — | Not catalogued | No OpenCode RERANK mapping | **Unsupported** |

Catalog prices deliberately use the maximum of primary and fallback where
applicable so the ledger cannot under-count a failed-over call; for the chat pair
the configured output price is `$0.50/M` even though the live primary metadata says
`$0.47/M`.

### Allowlist edge cases

The shipped pattern is
`OPENCODE_ALLOWED_MODEL_PATTERN=qwen3.8-flash|glm-5.3-flash|gpt-6-luna|jev-1.13|.*-free`.
A pattern match is necessary but not sufficient: the cheap-model guard also refuses
free-tier models, requires positive input **and** output prices, and rejects prices
above `--max-usd-per-million` (default `$1/M`).

- `jev-1.13` matches the pattern but is a **decision** model (`systemone` API), has
  `$0` output price, and is not a Gateway chat/Responses mapping. It is not usable
  through the current OpenAI-compatible adapter.
- `*-free` models match `.*-free`, but the guard explicitly refuses them because
  the OpenCode free tier was observed to be refused outside the OpenCode app
  (403 `FreeTierError`, 2026-09-25). They are not eligible for governed Gateway use.
- `big-pickle` is not matched by the shipped pattern and was also observed to be
  refused outside the OpenCode app. Not eligible.
- Any other model requires an explicit pattern extension, a catalog entry, a
  positive input/output price, and a passing guard. Do not widen the pattern
  casually.

---

## 3. Discovery is not capability validation

The live listing returned **110 models**: 83 chat, 5 decision, 12 embedding, 3
image, 2 realtime, 2 transcription, 3 video. Listing proves availability in the
catalog response; it does **not** prove that a given operation works through the
Gateway or that a given API path is accepted.

| Operation | Advertised in OpenCode model list | Gateway mapping exists | Fresh endpoint validation on 2026-11-29 | Recorded status |
|---|---|---|---|---|
| SYNTHESIZE (chat) | Yes | Yes (`qwen3.8-flash`, `glm-5.3-flash`) | **No** (inference prohibited) | Historically supported; revalidate before promotion |
| Streaming | Yes (chat models) | Yes | **No** | Historically supported; revalidate |
| RESPOND (Responses) | Yes | Yes (`gpt-6-luna`) | **No** | Historically supported; revalidate |
| EMBED | **Yes — 12 models now listed** | **No OpenCode mapping** | **No** | **Unsupported for planning** pending an approved embedding probe |
| RERANK | **No rerank model/API listed** | **No** | **No** | **Unsupported** |

Two concrete traps this snapshot avoids:

1. **`qwen3.8-flash` listing vs chat compatibility.** The 2026-11-29 live metadata
   recommends the `messages` API (`https://opencode.ai/inference/anthropic/v1`) and
   does not advertise `chat-completions`. The historical Gateway chat validation is
   from 2026-09-25. A passing `/models` guard therefore does **not** establish that
   the current chat-completions path still works. Treat it as conditional until an
   authorized capability run passes.
2. **Embeddings.** The live list now advertises 12 embedding models and an
   `api.embeddings` base URL. The earlier 2026-09-25 note that OpenCode had no
   `/embeddings` endpoint was a dated observation, not a permanent property; the
   new listing is *also* not endpoint proof. Because no embedding call was made and
   no OpenCode EMBED mapping exists, embeddings remain **unsupported** here. Do not
   infer support from OpenAI compatibility, a `/v1/embeddings`-shaped path, or
   `api.embeddings` metadata.

---

## 4. Selected discovered candidates (not necessarily allowlisted or catalogued)

All rows use provider identifier **`opencode`**. Prices and limits are from the
2026-11-29 `/models` response. “Gateway-reachable” means the model's advertised
protocol matches the current Gateway adapter (OpenAI-compatible chat completions or
Responses); it does not mean the endpoint was tested.

| Model ID | Advertised API | Context / max output | Price in/out per M | Allowlisted / catalogued | Gateway-reachable | Evidence / notes |
|---|---|---:|---:|---|---|---|
| `deepseek-v4.1-flash` | chat-completions | 1,000,000 / 384,000 | $0.12 / $0.48 | No / No | Yes (protocol) | Cheapest large-output chat-completions candidate; pilot 2/5 JSON-valid at 2048; not Gateway-validated |
| `glm-5.3-flash` | chat-completions | 1,000,000 / 131,072 | $0.15 / $0.50 | Yes / Yes (fallback) | Yes | Historical Gateway chat/stream pass; pilot 4/5 JSON-valid at 2048 |
| `deepseek-v4-pro` | chat-completions | 1,000,000 / 384,000 | $1.74 / $3.48 | No / No | Yes (protocol) | Pilot 5/5 JSON-valid at 2048; Phase 2 candidate; not Gateway-validated in this snapshot |
| `qwen3.8-flash` | messages | 1,000,000 / 131,072 | $0.15 / $0.47 | Yes / Yes (primary) | **Conditional** | Listed and allowlisted, but live metadata no longer recommends chat-completions; revalidate |
| `gpt-6-luna` | responses | 1,050,000 / 128,000 | $0.10 / $0.50 | Yes / Yes | Yes | Current Responses mapping; historical Responses pass |
| `gpt-5.6-luna` | responses | 1,050,000 / 128,000 | $0.20 / $1.20 | No / No | Yes (protocol) | Prior pilot 0/5 at 2048 (all length); not a quality recommendation |
| `gpt-6.2-sol` | responses | 1,050,000 / 128,000 | $2.00 / $10.00 | No / No | Yes (protocol) | Premium independent OpenAI-family Responses candidate; not validated |
| `kimi-k3.1-pro` | chat-completions | 1,048,576 / 1,048,576 | $2.00 / $10.00 | No / No | Yes (protocol) | Large-context/output family diversity; not validated |
| `glm-5.3` | chat-completions | 1,000,000 / 131,072 | $0.56 / $1.76 | No / No | Yes (protocol) | Higher-capability GLM tier; not validated |
| `mistral-large-4` | chat-completions | 524,288 / 262,144 | $0.68 / $2.09 | No / No | Yes (protocol) | Mid-cost family alternative; not validated |
| `claude-sonnet-5-5` | messages | 1,000,000 / 128,000 | $2.00 / $10.00 | No / No | **No** | Anthropic `messages` API; current Gateway adapter does not serve it |
| `gemini-3.5-flash` | interactions | 1,048,576 / 65,536 | $1.50 / $9.00 | No / No | **No** | Google `interactions`/`generate-content`; current Gateway adapter does not serve it |
| `jev-1.13` | systemone | 64,000 / — | $0.042 / $0 | Pattern only / No | **No** | Decision model; zero output price; not chat/Responses |
| `deepseek-v4.1-flash-free` | chat-completions | 200,000 / 32,000 | $0 / $0 | Pattern only / No | No under current guard | Free-tier guard refuses; historical 403 `FreeTierError` |
| `nemotron-3.5-lightning-free` | chat-completions | 262,144 / 262,144 | $0 / $0 | Pattern only / No | No under current guard | Free model; historical rate-limit/circuit-open and free-tier refusal |

The full 110-model listing, including decision, embedding, image, realtime,
transcription, and video models, is in
[`snapshot-2026-11-29.md`](./snapshot-2026-11-29.md).

---

## 5. Shortlist

This is a deliberately small shortlist for **explicit future registration**, not a
ranking and not a Phase 2 change. The Phase 2 candidates remain
`deepseek-v4-pro` and `glm-5.3-flash` exactly as registered on 2026-11-20.

| Tier / role | Candidate | Family | Price in/out per M | Why shortlisted | Caveat / next gate |
|---|---|---|---:|---|---|
| Budget chat | `deepseek-v4.1-flash` | DeepSeek | $0.12 / $0.48 | Cheapest live chat-completions model with 1M context and 384K output; structured output advertised | Limited pilot evidence (2/5 JSON-valid at 2048); add catalog entry, allowlist extension, then authorized capability run |
| Low-cost validated chat / fallback | `glm-5.3-flash` | GLM | $0.15 / $0.50 | Already catalogued; historical Gateway chat/stream pass; 4/5 JSON-valid pilot; live metadata still advertises chat-completions | Revalidate before treating as primary; keep as explicit fallback only |
| Quality chat | `deepseek-v4-pro` | DeepSeek | $1.74 / $3.48 | Strongest structural evidence in the 5-document pilot (5/5 JSON-valid); 1M context / 384K output; registered Phase 2 candidate | ~14× the input price of `deepseek-v4.1-flash`; 32K pilot exposed gateway-timeout/reconciliation issues, not a model-quality result |
| Cheap Responses | `gpt-6-luna` | OpenAI | $0.10 / $0.50 | Already catalogued; historical Responses create/get/delete/stream pass; low price | Revalidate Responses path; not a chat model |
| Premium independent Responses | `gpt-6.2-sol` | OpenAI | $2.00 / $10.00 | Independent family for review/quality tier; structured output and reasoning; Responses-compatible | No live endpoint evidence; higher spend; requires catalog/allowlist/price work |
| Family-diverse chat tier | `kimi-k3.1-pro` | Moonshot/Kimi | $2.00 / $10.00 | Chat-completions, 1M context and 1M output; family diversity from DeepSeek/GLM/OpenAI | No live endpoint evidence; price needs guard/catalog approval |

**Conditional, not promoted:** `qwen3.8-flash` is the current catalog primary and
remains allowlisted, but its 2026-11-29 metadata points at `messages`. Keep it
registered only if an authorized chat-completions check passes; otherwise use
`glm-5.3-flash` as the explicit primary and revise the catalog with review.

**Not shortlisted for governed GPU-7 use now:**

- Free models (`*-free`, `big-pickle`): pattern matches alone do not make them
  eligible; the guard refuses them and the free tier was historically refused
  outside the OpenCode app.
- Anthropic `messages` and Google `interactions` models: current Gateway adapter is
  OpenAI-compatible chat/Responses/embeddings/rerank, not those protocols.
- `jev-1.13`: decision model with zero output price, not chat/Responses.
- EMBED and RERANK: unsupported until freshly verified (§3).

Quality notes above are **pilot observations**, not rankings. The pilot used five
documents, at most 2048 output tokens for most models, and provider failures are not
model-quality failures.

---

## 6. Historical observations that must not harden into capabilities

### OpenRouter 403 — dated 2026-09-25

OpenRouter (`provider id: openai`) was unreachable from the test network on
2026-09-25 with Cloudflare **403 “Access denied by security policy”**, including
unauthenticated requests. This blocked benchmark step G5. It is a **dated
network/egress observation**, not a permanent capability of OpenRouter and not
evidence that its models are unavailable. The last successful live OpenRouter check
before that date was 20/20 with spend unchanged at `$0.00052275`. No OpenRouter
call was made for this 2026-11-29 snapshot; its rows are historical.

| Logical model | Provider model (historical) | Operation | Dim / context | Allowlist | Last known status |
|---|---|---|---|---:|---|
| `synanton-free-chat` | `liquid/lfm-2.5-2.6b:free` | chat, streaming | — | `.*:free` | 403 observed 2026-09-25; not refreshed |
| `synanton-free-chat` fallback | `nvidia/nemotron-3-super-120b-a12b:free` | chat | — | `.*:free` | Not refreshed |
| `synanton-free-responses` | `liquid/lfm-2.5-2.6b:free` | Responses | — | `.*:free` | Not refreshed |
| `synanton-free-embedding` | `nvidia/nemotron-3-embed-1b:free` | EMBED | 2048 / 32k | `.*:free` | Live-verified 2026-09-25; not refreshed |
| `synanton-free-embedding-nemotron-vl` | `nvidia/llama-nemotron-embed-vl-1b-v2:free` | EMBED | 2048 / 131k | `.*:free` | Live-verified 2026-09-25; not refreshed |
| `synanton-free-embedding-lfm` | `liquid/lfm-2.5-embedding-350m:free` | EMBED | 1024 / 512 tokens | `.*:free` | Live-verified 2026-09-25; not refreshed |

### OpenCode free tier — dated 2026-09-25

`*-free` and `big-pickle` were refused outside the OpenCode app with **403
`FreeTierError`**. This is a dated access-path observation, not a permanent model
property. The current guard still refuses these models by policy.

### Model naming and pilot caveats — 2026-11-20 / 2026-11-21

- There is no verified OpenCode Zen model named “DeepSeek V4.1 Flash Pro.” Use
  `deepseek-v4-pro` and `deepseek-v4.1-flash` as distinct IDs.
- The 32K truncation pilot was blocked by the Gateway's 120 s upstream timeout;
  two provider-dashboard records later showed HTTP 200 completions out of band.
  This is a gateway timeout/reconciliation finding, not a 32K success or failure
  claim.
- The 5-document pilot's cost and validity numbers are exploratory; they are not
  Phase 2 acceptance results.

---

## 7. How candidates are explicitly selected through the Gateway

There is no automatic model choice and no implicit fallback. Selection is a
catalog-driven, explicit operation:

1. **Platform names a logical model and operation** in `ExecutionRequest`
   (for example `synanton-external-chat` + `SYNTHESIZE`, or
   `synanton-external-responses` + `RESPOND`). The platform never sends an OpenCode
   provider model ID.
2. **Gateway catalog lookup.** The logical ID resolves to a provider
   (`opencode`) and a configured `provider-model-id` in
   `deployments/external/config/gateway-external.yaml`. Unknown logical IDs fail
   with `NOT_FOUND` / `model_not_found`.
3. **Fail-closed gates.** The Gateway checks provider enablement/health, the
   cheap-model allowlist, positive catalog prices, tenant daily budget, sensitivity
   tags, the external-routing kill switch, and concurrency. Any gate denial is
   terminal; it does not silently try another family or a local model.
4. **Provider rewrite.** The outbound payload carries the provider model ID; the
   Gateway restores the logical ID on every downstream body, including SSE chunks.
   Provider IDs are never exposed to the platform.
5. **Explicit fallback only.** A fallback is an ordered `fallbacks` entry in the
   catalog, with its own provider model ID, and it is guarded and priced too. With
   no such entry, failure is returned to the caller. Platform-side local fallback
   is rejected (`no_local_fallback`).
6. **Metering and provenance.** For each successful external execution the Gateway
   records usage and one PostgreSQL cost-ledger row, enforces the tenant budget,
   and preserves the provider `upstream_request_id`.

### How upstream model IDs are captured

- **Discovery:** `GET /models` (the same read path used by `--guard-only`) records
  the live provider model IDs and metadata. This is listing evidence, not endpoint
  evidence.
- **Configuration pin:** the catalog's `provider-model-id` is the exact upstream ID
  the Gateway will send. A candidate is not “selected” until that pin exists.
- **Per call:** the Gateway preserves `upstream_request_id`; provider request and
  response details are recorded in the run/provenance record. The provider does
  not expose an immutable model revision, so record the model ID, upstream request
  ID, response fingerprint, catalog/config hash, price version, and timestamp.
- **Downstream:** only the logical ID is visible to the platform and returned in
  result bodies. `GetModels` advertises logical IDs only.

Before a candidate is promoted, require all of: live `/models` listing, an
authorized endpoint capability pass for the intended operation, a positive
input/output price, an explicit allowlist match, a catalog entry, an explicit
fallback decision, and a budget/sensitivity review.

---

## 8. Pricing, spend, allowlist, budget, sensitivity, kill switch, no fallback

| Control | Setting / behavior | Status |
|---|---|---|
| **Allowlist** | `OPENCODE_ALLOWED_MODEL_PATTERN=qwen3.8-flash\|glm-5.3-flash\|gpt-6-luna\|jev-1.13\|.*-free`; startup fails if any catalog model for the provider does not match; `--guard-only` also requires live listing, positive input/output price, and ≤ `$1/M` | Enforced |
| **Per-run cap** | `gpu7-check --max-spend-usd` default `$0.01`; spend estimated from Gateway-reported token usage × catalog prices on the OpenCode arm (no provider usage API) | Enforced for capability runs; not exercised here |
| **Daily budget** | `GPU7_DEFAULT_DAILY_USD=5.00`; `GPU7_SMOKE_DAILY_USD=0.05` for `smoke-tenant`; benchmark tenants `0.000001`; enforced from the cost ledger per UTC day | Enforced |
| **Cost ledger** | One PostgreSQL row per successful external execution; prices feed budget enforcement | Enforced |
| **Sensitivity** | `sensitivity.block-external-tags: [sensitive, pii]`; tagged requests are denied external routing | Enforced, fail closed |
| **Kill switch** | `routing.external-enabled: true`; setting false denies **all** external routing (fail closed). A persisted runtime control exists; static config changes need a restart | Enforced |
| **No implicit fallback** | No local/GPU-5 fallback in external mode (`no_local_fallback`); unknown model → `model_not_found`; provider not configured → `provider_not_configured`; capability gap → `capability_not_supported`; only explicit catalog `fallbacks` are tried | Enforced |
| **Credentials** | Provider keys flow as `${ENV_VAR}` references from git-ignored `.env`; never inline, never logged | Verified by existing GPU-7 tests |

The guard run for this snapshot did not perform a paid call, so the per-run cap and
daily budget were not consumed. They must still be set for any authorized
capability run.

---

## 9. Snapshot scope and known gaps

- **Refreshed:** OpenCode model-list metadata on 2026-11-29 (110 models), including
  IDs, canonical IDs, advertised APIs, context/output limits, text prices, and
  current allowlist/catalog status.
- **Not refreshed:** actual endpoint behavior for any OpenCode operation on
  2026-11-29; OpenRouter availability; embedding vector dimensions on OpenCode;
  rerank support.
- **Pricing drift:** catalog prices are deployment inputs, not live provider
  quotes. Re-check the live list and catalog prices before any spend authorization.
- **Protocol drift:** live metadata now recommends `messages` for `qwen3.8-flash`
  and advertises embeddings, while historical Gateway evidence assumes
  OpenAI-compatible chat/Responses and no embeddings. Treat these as revalidation
  triggers, not capability changes.
- **Revision pinning:** the provider does not expose an immutable model revision;
  provenance must rely on model ID, upstream request ID, response fingerprint, and
  config/price hashes.

---

## 10. Guard-only runbook

Run from the sibling `gpu-runtime` repository. This reads the key from the existing
git-ignored environment/`.env` and calls only the model list (no inference, no
spend). It prints a masked key prefix and length, never the key.

```bash
cd /home/aminin/workspace/synanton/gpu-runtime
source tools/gpu7-check/.venv/bin/activate

# OpenCode arm: live listing + cheap-model/allowlist/price guard only
GPU7_EXTERNAL_PROVIDER=opencode \
  python tools/gpu7-check/gpu7_check.py --provider opencode --guard-only
```

If and only if OpenRouter egress is available, the separate free-model guard is:

```bash
python tools/gpu7-check/gpu7_check.py --provider openrouter --guard-only
```

If the key or network is absent, the command exits before any provider call. Mark
the snapshot **NOT REFRESHED** and retain the last dated evidence. Do not substitute
cached or invented values for current data.

**Not run here — requires separate authorization because these perform inference:**

```bash
# Authorized capability run (chat/stream/Responses + denial checks; bounded spend)
python tools/gpu7-check/gpu7_check.py --provider opencode \
  --max-usd-per-million 1.0 --max-spend-usd 0.01

# Authorized embedding characterization (provider calls; separate approval)
python tools/gpu7-check/embed_probe.py \
  --out ../platform/demo-data/eval/retrieval-benchmark/results/G0-embed-probe.json
```

Do not run `--compose`, `--live`, or any K8S command as part of a catalog-only
snapshot task.

---

## 11. Safety attestation

**No inference and no spend occurred.** This task made no `Execute`,
`ExecuteStream`, chat/completions, Responses, embedding, or reranking call. It read
the existing repository docs/config and performed a read-only OpenCode model-list
discovery through `gpu7-check --guard-only`, which exited 0. Model-list discovery is
not metered; no cost-ledger rows were created. No credentials or provider switches
were changed, no K8S command was run, and nothing was committed or pushed.

**Snapshot status:** *model list refreshed 2026-11-29; endpoint capabilities not
refreshed.* Embeddings and reranking remain **unsupported** until freshly verified.
The OpenRouter 403 remains a **dated observation**, not a permanent capability.

---

## References

- `gpu-runtime/deployments/external/config/gateway-external.yaml` — provider
  registry, catalog, allowlist, sensitivity, budget, kill switch.
- `gpu-runtime/deployments/external/.env.example` — model IDs, prices, budgets.
- `gpu-runtime/tools/gpu7-check/README.md` and `gpu7_check.py` — secret-safe
  discovery, `--guard-only`, cheap-model guard, capability checks.
- `gpu-runtime/deployments/external/gpu-7-implementation-plan.md` — OpenCode arm
  rationale and dated probe results.
- `gpu-runtime/doc/GPU-5  GPU-6  GPU-7 Deployment Plan.md` — contract, model
  discovery, routing, capability errors.
- `platform/docs/acceptance/gpu7-phase2-dev-evaluation-registration-2026-11-20.md`
  — Phase 2 candidates and no-fallback controls.
- `platform/docs/acceptance/gpu7-pilot-reconciliation-2026-11-20.md` and
  `platform/docs/acceptance/artifacts/gpu7-phase2-2026-11-20/` — pilot usage,
  validity, and model ID reconciliation.
- `platform/docs/research/retrieval-evaluation-benchmark-plan.md` §6 Phase B1-G —
  OpenRouter free embedding arms, dimensions, contexts, and historical 403.
- `platform/docs/research/gpu-plane-integration-tickets.md` — shared gRPC client,
  no direct provider calls from the platform, G5 blocked by OpenRouter 403.
- [`snapshot-2026-11-29.md`](./snapshot-2026-11-29.md) — full live model listing.
