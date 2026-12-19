---
title: "Historical Diagnostic Capture Inventory (2026-12-19)"
status: "in-progress"
last_reviewed: "2026-12-19"
owner: "andreminin"
issue: "#830"
---

# Historical Diagnostic Capture Inventory

**Scope:** First evidence-producing inventory pass for #830, covering the SCEP diagnostic capture
directory (`LLM_EXTRACTION_CAPTURE_*`) and adjacent historical capture artifacts. No raw captured
content is reproduced here.

**Baseline inspected:** Platform `main` at `db783d9c` (post-#1109/#1110/#1111), Content Extractor
sibling checkout at `c58a097`.

**Inventory status:** Partial. Repository, current workstation, CI workflow definitions, local
Compose/demo configuration, and local artifacts were checked. Live deployed/shared environments,
other developer machines, and historical runtime overrides were not accessible and remain
**unknown**, which is treated as potentially tenant-bearing. The #1109 structural gate remains
unchanged and enforced.

## Method and evidence

- Searched current repository configuration, docs, Compose files, k8s manifests, workflows, and
  scripts for `LLM_EXTRACTION_CAPTURE_*`, `captureEnabled`, `captureDir`, and capture-store
  references.
- Searched git history with `git log --all -S'LLM_EXTRACTION_CAPTURE_ENABLED'` and checked changed
  paths; changes were limited to application code, the default configuration, and security docs.
- Checked the current shell environment for `LLM_EXTRACTION_CAPTURE_*` variables.
- Searched `/home/aminin/workspace` and `/tmp` for files matching `quarantine-*.jsonl` or
  `parse-failure-*.json`, excluding dependency/cache/build internals, and inspected local
  `build-local-old/run-*-captures` directory metadata without printing raw contents.
- Verified the two tracked capture files through `git ls-files` and their SHA-256 hashes.

## Environment inventory

| Environment / scope | Operator / owner | Extraction has run? | Current capture configuration | Historical capture status | Capture locations / residual state | Data classification | Disposition / status |
|---|---|---|---|---|---|---|---|
| **Current developer workstation (M70Q)** | `andreminin` | Yes, local tests/evaluation | No `LLM_EXTRACTION_CAPTURE_*` variables in current shell; `application.yml` defaults `capture-enabled=false`, path/env/classification blank | Explicit local evaluation capture used for gateway evaluation and unit/integration tests; no production/tenant deployment indicated | Tracked evaluation captures: 2 files under `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/` (1,116 bytes each; hashes in §Residual artifacts). No runtime-layout capture files under workspace/home/tmp beyond these. Untracked local synthetic run bundles under `build-local-old/run-v*-captures` are adjacent evaluation run captures, not `FileSystemCaptureStore` output | Tracked captures: IT Books evaluation fixture text + generated output, not customer tenant data. `build-local-old`: synthetic `synthetic-ingestion` fixture data; two dirs contain local test `token.txt` files (contents not inspected) | Tracked evaluation captures are immutable historical evidence; do not modify without evaluation governance. Local `build-local-old` bundles should be secured/removed locally and never committed; no production capture claim |
| **Local Compose / local real demo** | Local developer | Yes by prior demo/acceptance runs | Compose overlays and `scripts/run-local-real-demo.sh` set no `LLM_EXTRACTION_CAPTURE_*` variables; defaults apply | No repository evidence of capture enablement; capture path is not mounted in Compose | No `quarantine-*.jsonl` / `parse-failure-*.json` found under known demo data roots | Local demo/synthetic fixture data; no confirmed capture artifacts | Clean for configuration; ephemeral container paths are not persistent. Recheck if future demo config enables capture |
| **GitHub Actions CI** | Platform CI | Yes (test/build/demo jobs) | No workflow or CI script sets `LLM_EXTRACTION_CAPTURE_*`; defaults apply | No CI config path enables capture; tests use explicit `@TempDir` capture stores for unit/integration tests | Ephemeral runner paths are not persisted; no capture artifacts uploaded | Synthetic/unit-test fixtures | Clean; ensure future workflows never set capture enablement without #830 controls |
| **Repository-tracked evaluation evidence** | Evaluation owner (`andreminin` / IT Books evidence) | Yes, `gateway-eval-v1` evaluation | Explicit evaluation capture output, not a deployed environment | Documented in `docs/implementation/it-books/prompt-response-error-analysis.md`; only parse-failure/quarantine interactions are captured | `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/parse-failure-ac572ef5-0332-42f7-9500-fe2408d8c362.json` and `parse-failure-dfa0246e-460b-4303-a898-5739c7301e01.json` (tracked; 2,232 bytes total) | Evaluation fixture text + generated model output; not tenant data | Retained as immutable evaluation evidence; repository access applies; covered by historical evidence policy rather than runtime capture retention |
| **Local evaluation run bundles (untracked)** | Local developer | Yes, synthetic ingestion runs v4/v5/v6a/v6a2/v6a3 | Not a runtime capture environment; files are local API/run evidence bundles | Created by local evaluation/demo runs; unbounded git-untracked workspace state | `build-local-old/run-v4-captures` (13 files), `run-v5-captures` (10), `run-v6a-captures` (14), `run-v6a2-captures` (18), `run-v6a3-captures` (16): 71 files, 481,426 bytes total. All reference `synthetic-ingestion` / `synthetic-distributed-systems-primer-v1`. `run-v6a2-captures/token.txt` and `run-v6a3-captures/token.txt` exist (local bearer tokens; contents not inspected) | Synthetic fixture data + generated run output + local test credentials | Disposition: remove or secure local copies; add/keep out of commits; never treat as production capture. Confirm token revocation/expiry as local hygiene |
| **Homelab Kubernetes / deployed demo / PoC** | Homelab / deployment owner | Yes historically for demo, but runtime overrides unverified | Repository manifests set no `LLM_EXTRACTION_CAPTURE_*` variables; application default is disabled | **Unknown** — live ConfigMaps/Deployments/Secrets, old pod/job environments, and historical deployment configuration were not inspected in this pass | **Unknown** — remote capture directories not inventoried; live cluster access not available in this session | Potentially tenant-bearing until proven otherwise | **Unknown / active investigation:** verify deploy manifests/runtime env history and residual files; keep capture disabled |
| **Staging / pre-production** | Owner not recorded in repository | Unknown | No repository deployment definition identified | **Unknown** | **Unknown** | Potentially tenant-bearing until proven otherwise | **Unknown / active investigation:** confirm whether this environment exists and who owns access |
| **Shared DEV** | Owner not recorded in repository | Unknown | No repository deployment definition identified | **Unknown** | **Unknown** | Potentially tenant-bearing until proven otherwise | **Unknown / active investigation:** inventory before any capture use |
| **Other developer machines / analyst sandboxes** | Multiple / unknown | Unknown | Current machine checked only | **Unknown** | **Unknown** | Potentially tenant-bearing until proven otherwise | **Unknown / active investigation:** collect per-machine confirmation from each owner |

## Residual artifact detail

### Tracked evaluation captures (known, non-tenant evaluation fixture)

- Path: `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/`
- Files: 2 `parse-failure-*.json` files, 1,116 bytes each, tracked in git.
- SHA-256:
  - `0e82ea95eff6165acbb26db13f55953a92ade8e4fe1daebda846740b316810e8`
  - `4a7c3d83080fa3225a6226e083b7dcbe80817a3397ec964a446d38ebfc662aed`
- Provenance: documented as IT Books evaluation fixture captures; no tenant data. Disposition:
  retain as immutable evaluation artifact; access governed by repository permissions.

### Adjacent local evaluation bundles (untracked, synthetic)

- Path: `build-local-old/run-{v4,v5,v6a,v6a2,v6a3}-captures/`
- Totals: 71 files / 481,426 bytes; all metadata identifies source
  `synthetic-distributed-systems-primer-v1` under tenant `synthetic-ingestion`.
- Security hygiene: `run-v6a2-captures/token.txt` and `run-v6a3-captures/token.txt` are local test
  token files; contents were not read. Remove or secure these directories locally and keep them out
  of git.

## Historical configuration finding

In current and historical repository-controlled configuration, no Compose file, k8s manifest,
workflow, or demo script sets `LLM_EXTRACTION_CAPTURE_ENABLED=true` or supplies a capture directory.
The capture path was used by explicit local evaluation tooling/tests (`GpuSemanticEvaluation` and
capture-store tests). Earlier code allowed capture when enabled + path were set outside production;
that was narrowed by PR #1109 (`35a813de`) to **isolated development + synthetic-only** policy,
with all other/unknown scopes failing closed. This inventory does not establish that remote
deployment histories or undocumented environments never enabled the older gate.

## Priority decision

**Decision: Branch 1 (conservative active governance investigation) until unknown environments and
deployment history are verified.** No confirmed tenant-data capture was found in inspected
repository/current-workstation/CI/local-demo scopes; the only known residual capture artifacts are
evaluation-fixture/synthetic materials. However, staging/shared-DEV/deployed-demo/developer-machine
scopes and historical runtime overrides are unknown, and unknown environments/data classifications
must remain treated as potentially tenant-bearing. Keep the #1109 structural gate enforced and do
not enable capture in any new scope while inventory continues.

## Unknowns requiring investigation / next actions

- [ ] Enumerate every environment where `synflux`/extraction has run, including shared DEV,
      staging/pre-production, homelab Kubernetes, PoC/demo, CI, and each developer machine; record
      operator and access path.
- [ ] Inspect live deployment manifests, ConfigMaps/Secrets, and historical deployment/configuration
      records for `LLM_EXTRACTION_CAPTURE_ENABLED`, `LLM_EXTRACTION_CAPTURE_DIR`,
      `LLM_EXTRACTION_CAPTURE_ENV`, and `LLM_EXTRACTION_CAPTURE_DATA_CLASSIFICATION` (and older
      aliases); record enabled/disabled/unknown per environment.
- [ ] Search each environment's configured capture path for residual `quarantine-*.jsonl` and
      `parse-failure-*.json` files; record counts/classification without copying raw content.
- [ ] Confirm ownership/access for remote capture storage; assign ops-access contributors where
      access is missing.
- [ ] Confirm tracked evaluation captures remain under immutable evaluation-evidence custody and are
      excluded from any runtime capture cleanup.
- [ ] Remove/securely dispose of local `build-local-old` evaluation captures and token files per
      local hygiene; verify they are not committed.
- [ ] Re-run this inventory quarterly and after any new environment or extraction deployment; update
      #830 with the decision and residual-data disposition.

## Acceptance status for #830

This document starts the inventory work item and records known evidence plus unknowns. It does
**not** mark #830’s inventory acceptance complete: remote/undocumented environments and residual
data remain to be verified. KMS, durable audit, and retention-exception implementation remain
blocked on completing that scope.
