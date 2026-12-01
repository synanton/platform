# External Model Research

**Status:** K8S-independent research preparation. No inference, GPU allocation, provider spend, or benchmark execution.

| Document | Issue | Contents |
|---|---|---|
| [historical-evidence.md](historical-evidence.md) | #1010 | Source-linked audit of GPU-5/GPU-7 evidence, dates, limitations, reuse recommendations |
| [gpu5-candidate-matrix.md](gpu5-candidate-matrix.md) | #1011 | 16-GB GPU-5 candidate matrix, configuration pins, smoke fixture, execution prerequisites |
| [gpu7-catalog/](gpu7-catalog/) | #1012 | Dated OpenCode catalog snapshot, capability matrix, shortlist, guard-only runbook |
| [preflight/](preflight/) | #1015 | Execution preflight, prompt/schema pins, budgets, stop conditions, separate GPU-5/GPU-7 authorization request |
| [preflight/execution-preflight-v2.md](preflight/execution-preflight-v2.md) | #1030 | Semantic-only GPU-7 preflight: 16K ceiling, reasoning controls, strict JSON schema, deterministic binder, new authorization required |
| [preflight/execution-preflight-luna.md](preflight/execution-preflight-luna.md) | #1038 | GPT-6 Luna contextual semantic preflight: Responses API, evidence quotes, 4K/16K, $0.25 cap |
| [occurrence-enumeration/](occurrence-enumeration/) | #1042 | Offline diagnosis of surface deduplication vs occurrence-complete extraction; synthetic fixture, prompt variant, metrics |
| [preflight/execution-preflight-luna-occurrence.md](preflight/execution-preflight-luna-occurrence.md) | #1042 | Occurrence-complete Luna preflight: revised prompt, contextual binder, Responses API, new authorization required |
| [preflight/execution-preflight-luna-prompt-v2.md](preflight/execution-preflight-luna-prompt-v2.md) | #1053 | Prompt-v2 8K Luna preflight: exact surfaces, policy gate, new authorization required |

## Boundaries

- Historical metrics are not current Gold v2 results.
- Candidate matrices are planning only; no model is reported as tested without an actual run record.
- GPU-7 catalog/model-list discovery is not inference capability proof.
- No production provider change, provider spend, K8S operation, or authoritative V6-A/V6-B run is authorized.
- Raw model candidates and evaluated outputs remain separate.
