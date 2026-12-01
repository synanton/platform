# Luna generation provenance audit

Status: offline audit for #1070. Historical artifacts are frozen and were not rewritten.

The V1 Luna runner hardcoded `evidence.extractionGeneration` to `gpu7-gpt-6-luna-context-v1`. The table records the observed mismatch between the candidate field and the run package.

| Run package | Candidate count | Stamped generation | Run ID | Status |
|---|---:|---|---|---|
| `gpu7-gpt-6-luna-context-v1` | 8 | `gpu7-gpt-6-luna-context-v1` | `gpu7-gpt-6-luna-context-v1` | match |
| `gpu7-gpt-6-luna-occurrence-v2-8k` | 71 | `gpu7-gpt-6-luna-context-v1` | `gpu7-gpt-6-luna-occurrence-v2` | mismatch |
| `gpu7-gpt-6-luna-prompt-v2-8k` | 83 | `gpu7-gpt-6-luna-context-v1` | `gpu7-gpt-6-luna-prompt-v2-8k` | mismatch |
| `gpu7-glm-5.3-flash-semantic-v1` | 1 | `gpu7-glm-5.3-flash-semantic-v1` | `gpu7-glm-5.3-flash-semantic-v1` | match |
| `gpu7-glm-5.3-flash-lexical-v1` | 0 | n/a | `gpu7-glm-5.3-flash-rev3-lexical-v1` | empty |

## Authoritative provenance

For affected historical packages, the run `manifest.json`, provider-call artifacts, and `SHA256SUMS` remain authoritative. The stale candidate-level field is preserved for audit and is not silently corrected.

## Runner correction

New Luna runs derive `extractionGeneration` from the selected pinned run configuration, include it in the manifest, stamp candidates with the same value, and fail closed if run generation or candidate generation disagree before artifacts are written and before any provider invocation.

In this runner, the extraction generation and run ID are the same lifecycle value. If a future runner reuses one extraction across multiple run packages, the two identifiers must be separated rather than forced equal.
