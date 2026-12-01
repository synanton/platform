# GPT-6 Luna Prompt-v2 8K Preflight — Gold v2 Revision 3

**Status:** `AWAITING_DURABLE_AUTHORIZATION`
**Readiness gate:** [`readiness/luna-prompt-v2/readiness-gate.md`](../readiness/luna-prompt-v2/readiness-gate.md)
**No inference, provider spend, GPU allocation, K8S operation, or V6-A/V6-B execution is authorized by this document.**

## Pinned inputs

| Field | Pin |
|---|---|
| Gold dataset | `revision3/gold-v2-adjudicated.json` |
| Gold digest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| Canonical digest | `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |
| Prompt | `occurrence-enumeration/occurrence-prompt-v2.txt` |
| Prompt digest | `sha256:3dd9412bc9bbff63ea25e6002416a6872980bd21e63a58ab0247a0749dc79f63` |
| Schema | `contracts/lexical-mentions-context-v1.schema.json` |
| Schema digest | `sha256:c339e91ff988075754ee159139e2194d118214078cb35c95673ae9037fe85475` |
| Surface policy | `gold-v2-exact-surface-v1`, commit `96228130` |
| Binder | contextual-v1, commit `6a5cd373` |
| Evaluator | `layered-occurrence-v1` |
| Harness | `gold-v2-luna-runner-v1`, prompt-v2 mode |

## Provider and model

- Provider: `opencode`
- Model: `gpt-6-luna` (`openai/gpt-6-luna`)
- API: Responses
- Base URL: `https://opencode.ai/inference/openai/v1`
- Price: $0.10 input / $0.50 output per M

## Experiment

| Field | Value |
|---|---|
| Experiment ID | `E2-GPU7-GPT6LUNA-CTX-V3` |
| Calls | 2 max: probe + lexical extraction |
| Input / output | 8K / 16K per call |
| Reasoning | effort `none`; exposed reasoning rejected |
| Structured output | Responses `text.format` strict JSON schema; schema-requested/response-validated only |
| Spend cap | **$0.25 total**; pre-call estimate $0.017984 for two calls |
| Fallback / retries | none |
| Run directory | `revision3/model-runs/gpu7-gpt-6-luna-prompt-v2-8k/` |

## What changes

Only the prompt revision changes from the frozen 8K Luna run:

- exact source/full-token surfaces;
- independent heading, definition, table, and body occurrences;
- no heading/definition deduplication;
- combined-expression boundary preservation;
- Algorithm vs Concept discipline.

Schema, binder, evaluator, Gold, input/output limits, and spend cap are unchanged.

## Offline gate

The readiness gate passes with 0 provider calls:

- representative-only under-enumerates;
- occurrence-complete reaches 100% synthetic recall and additional-occurrence recall;
- surface policy rejects singular-inside-plural and substring boundaries;
- combined-expression overlap rejected;
- heading/body occurrences independent;
- binder resolves complete fixture and rejects invalid quotes;
- prompt digest pinned.

## Authorization

A new durable owner authorization is required. The previous 8K authorization
`AUTH-GPU7-GPT6LUNA-CTX-V2-8K-20261130T165204Z` is consumed and cannot authorize
this prompt-v2 run.

The runner verifies `authorization-approval-luna-prompt-v2.yaml` before any provider
request: status, experiment ID, provider/model/API, 2 calls, 8K/16K caps, $0.25 cap,
fallback NONE, lexical-only scope, Gold digest, and prompt/schema/canonical digests.
A missing or mismatched approval fails closed before any network call.
