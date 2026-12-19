---
title: "Capture Governance Environment Inventory Matrix"
status: "in-progress"
owner: "andreminin"
issue: "#830"
last_reviewed: "2026-12-19"
---

# Capture Governance Environment Inventory Matrix

**Canonical inventory matrix for #830.** This matrix is the single environment/ownership view for
diagnostic capture (`LLM_EXTRACTION_CAPTURE_*`, `quarantine-*.jsonl`, `parse-failure-*.json`, and
equivalent historical artifacts). It does not replace the detailed evidence in
[capture-inventory-2026-12-19.md](./capture-inventory-2026-12-19.md); it records the ownership,
evidence status, access gaps, and exit criteria for every known scope.

**Owner convention:** the `Owner` column is the accountable operator/evidence owner. Where the
environment operator is not yet identified, `@andreminin` is explicitly accountable for identifying
the operator and obtaining evidence; that is not a clean result. `Reviewer` records the current
reviewer; `TBD` means no reviewer has accepted the row.

**Unknown is not clean.** A scope with no evidence, inaccessible storage, or unknown historical
configuration is `UNKNOWN` and treated as potentially tenant-bearing until one of the explicit exit
outcomes is recorded: verified no capture capability/historical capture; capture occurred with
artifacts located and disposition documented; or status/location unknown with an owner,
remediation action, and risk-acceptance decision where applicable.

## Status legend

| Status | Meaning |
|---|---|
| **VERIFIED-NO-CAPTURE** | Evidence covers current/historical configuration and accessible residual stores; no capture capability or diagnostic capture artifacts found for the stated scope. |
| **VERIFIED-NON-TENANT-EVAL** | Explicit historical evaluation capture exists, is non-tenant fixture/generated evidence, and is retained immutably under evaluation custody. |
| **INSPECTED-GAPS-OPEN** | Inspection completed with evidence, but explicit historical/storage gaps remain unresolved; not marked clean until remediation or risk acceptance is recorded. |
| **UNKNOWN** | Not yet inspected or access/owner unavailable; treated as potentially tenant-bearing. No cleanup/clean determination may be recorded. |

## Matrix

| ID | Environment / scope | Owner | Reviewer | Evidence source and inspection date | Access limitations | Capture status (current / historical) | Data classification | Artifact disposition | Status and exit criterion |
|---|---|---|---|---|---|---|---|---|---|
| **E-01** | Current developer workstation (`M70Q`) | `@andreminin` | `@andreminin` (self-check) | `capture-inventory-2026-12-19.md` local env/config/filesystem/hash checks, 2026-12-19 | Only this user's workstation/workspace/home/tmp checked; no other OS users or remote machines | No `LLM_EXTRACTION_CAPTURE_*` in shell; application default disabled. Historical local evaluation/unit-test capture only; 2 tracked IT Books parse-failure captures | Evaluation fixture/generated text (non-tenant); local synthetic fixture data | Tracked evaluation captures immutable and unchanged; 71 local synthetic bundle files removed; 2 expired HS256 test JWTs assessed and removed; no pending capture cleanup | **VERIFIED-NO-CAPTURE** (no runtime/tenant capture); tracked eval evidence is **VERIFIED-NON-TENANT-EVAL**. Exit met for this scope; re-inventory quarterly and on new extraction deployment |
| **E-02** | Local Compose / local real demo / local integration tests | `@andreminin` | `@andreminin` (self-check) | Repository Compose/script grep and known local data-root search in inventory, 2026-12-19 | Only current local configuration/data roots checked; historical container writable layers not forensically searched | No Compose/demo script sets `LLM_EXTRACTION_CAPTURE_*`; no capture path mounted; no residual capture files found | Local demo/synthetic fixture data | No capture artifacts found; no capture cleanup required | **VERIFIED-NO-CAPTURE** (current local configuration). Exit met; recheck if Compose/demo config changes |
| **E-03** | GitHub Actions CI — repository-managed workflows, build/test lanes, ephemeral integration tests | Platform CI / `@andreminin` | `@andreminin` (self-check) | `.github/workflows` scan for capture variables, `runs-on` and `self-hosted`; all workflows use `ubuntu-latest`; no self-hosted references; inventory 2026-12-19 | Repository-managed workflows only; external/org-managed runners are tracked in E-04b, and historical runner state is not retained | No workflow/script sets capture variables; tests use temporary capture stores; no persisted CI capture artifacts | Synthetic/unit-test fixtures | No persisted artifacts; no cleanup required | **VERIFIED-NO-CAPTURE** (repository-managed CI). Exit met for E-03; separate E-04a/E-04b scope applies to runner infrastructure |
| **E-04a** | Repository-scoped self-hosted runners / repository-managed GitHub Actions workflows | Platform CI / `@andreminin` | `@andreminin` (self-check) | `gh api repos/synanton/platform/actions/runners` → `{"total_count":0,"runners":[]}`; `.github/workflows` and full workflow Git history use only `ubuntu-latest`, zero `self-hosted` references; 50 recent workflow runs / 145 jobs all `runner_group_name=GitHub Actions`, `labels=ubuntu-latest`; no Jenkins/GitLab/CircleCI/Buildkite/Azure CI definitions; no homelab runner namespaces/workloads; 2026-12-19 | Repository API scope only; org-managed runner registry/runner groups tracked in E-04b; historical job metadata sampled (50 runs), not exhaustive | No repository-scoped self-hosted runner or workflow capture configuration; CI capture only temporary test stores; no persisted artifacts | Synthetic/unit-test fixtures; non-tenant | No persisted artifacts; no cleanup required | **VERIFIED-NO-CAPTURE** (repository-scoped self-hosted runners and workflows). Exit met for E-04a; recheck on new workflow/runner label or `self-hosted` introduction |
| **E-04b** | Organization-managed GitHub Actions runners/runner groups and any external org-managed CI environments | `@andreminin` (GitHub org admin; co-admin `@lucentrix`) | `TBD` (org-admin confirmation recommended) | Org membership/role via `gh api user/memberships/orgs/synanton` → `active/admin`; org admins `andreminin`, `lucentrix` via `gh api orgs/synanton/members?role=admin`; `gh api orgs/synanton/actions/runners` and `/actions/runner-groups` → HTTP 403 (token lacks `admin:org` or fine-grained runners permission); repo/workflow evidence only shows GitHub-hosted `ubuntu-latest`; 2026-12-19 | Current CLI token scopes are `gist`, `read:org`, `repo`, `workflow`; cannot retrieve org runner/runner-group inventory or org-managed CI policy; required org-level workflows/runner assignment unverified; no risk acceptance recorded | **UNKNOWN** for org-level runner registry/assignment; no synanton workflow observed targeting self-hosted labels | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — ACCESS GAP / NOT CLEAN.** Exit: org admin `@andreminin`/`@lucentrix` confirms via GitHub Organization Settings → Actions → Runners/Runner groups or authorizes `admin:org`/fine-grained runners read and records authoritative `gh api orgs/synanton/actions/runners` + `/runner-groups` output; if runners/groups exist, identify owner/host/workspace/storage, inspect capture config/artifacts, classify/disposition; if none, record authoritative empty result with reviewer/date; otherwise explicit risk-acceptance decision |
| **E-05** | Homelab Kubernetes cluster (`synanton`, `gpu-plane`; empty `synanton-gate1`/`ontony-training`; local-real-demo PoC) | `@andreminin` / homelab cluster admin | `@andreminin` (self-check) | Cluster/workload/template/configmap/secret-key scans, rollout history, node1 image-cache inspection, PV/storage mapping, root mapped-path search and read-only Longhorn `debugfs` scan, 2026-12-19 | Longhorn `synflux-content-cache` detached/robustness unknown; node2 replica bitmap error/unreadable; earlier `synflux` revisions 1–79/81/89 pruned; no API audit logging; Cassandra quarantine tables not logically queried (StatefulSet scaled 0) | Current env unset/default disabled; retained `synflux` revisions 80,82–88,90–92 and `extraction-gateway` 1–6 have no capture config; mapped storage has no `quarantine-*.jsonl`/`parse-failure-*.json`; no diagnostic capture names in readable Longhorn caches; historical pre-retained revisions not auditable | Readable caches demo/eval/synthetic; structured Cassandra quarantine data separately governed (minimal/empty-looking `Data.db`); historical unverified window conservatively treated potentially tenant-bearing | No diagnostic capture artifacts found; no diagnostic capture cleanup required. Existing structured `quarantine_*` tables remain under #845/#830 controls; legacy `content-cache` lifecycle owned by storage owner; tracked eval evidence untouched | **INSPECTED-GAPS-OPEN — NO CAPTURE EVIDENCE; NOT CLEANLY CLOSED.** Exit: cluster/storage owner records either (a) repair/read-only verification of the degraded Longhorn replica if full replica-level proof is required, or (b) explicit risk acceptance for the unreadable replica and historical audit gap; record structured quarantine evidence under #845/#830 |
| **E-06** | Repository-tracked evaluation evidence store (`evaluation/it-books/.../gateway-eval-v1/capture/...`) | Evaluation owner `@andreminin` | `@andreminin` (self-check) | `git ls-files` and `sha256sum` verification in inventory, 2026-12-19 | Repository access restricted; immutable evaluation evidence not runtime storage | Explicit historical evaluation captures: 2 parse-failure files, 1,116 bytes each | Evaluation fixture text + generated output; non-tenant | Retain immutably; do not edit/delete; hashes `0e82ea95...` and `4a7c3d83...` unchanged | **VERIFIED-NON-TENANT-EVAL**. Exit met; preserve as immutable evaluation evidence and exclude from runtime capture cleanup |
| **E-07** | Staging / pre-production environment | Environment owner unconfirmed; `@andreminin` accountable for identifying operator | `TBD` | No evidence collected | Unknown existence, owner/access, deployment history, persistent storage and residual locations | **UNKNOWN** | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — NOT CLEAN.** Exit: confirm existence/owner/access; inspect current and historical config/images/storage mapping and artifact search; classify/disposition; or explicit risk-acceptance decision |
| **E-08** | Shared DEV environment | Environment owner unconfirmed; `@andreminin` accountable for identifying operator | `TBD` | No evidence collected | Unknown existence, workloads/overrides, owner/access, persistent storage and residual locations | **UNKNOWN** | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — NOT CLEAN.** Exit: identify operator/access; inspect current/historical workloads, overrides, storage and artifacts; classify/disposition; or explicit risk-acceptance decision |
| **E-09** | Other developer machines / analyst sandboxes (each machine/scope) | Each machine operator (no attestations yet); `@andreminin` accountable for collecting | `TBD` | Only M70Q (E-01) inspected; no attestations collected | Unknown number of machines/sandboxes; local config/storage locations and user access unknown | **UNKNOWN** | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — NOT CLEAN.** Exit: collect per-machine owner attestation with capture status, config/storage locations and residual disposition; or explicitly record unresolved/risk acceptance |
| **E-10** | Remote capture directories / external storage (NFS, object stores, ad-hoc mount paths) | Storage owner unconfirmed; `@andreminin` accountable for identifying owner/access | `TBD` | No remote locations identified beyond homelab mapped storage (E-05) | Unknown external storage locations, owners, access scope and historical contents | **UNKNOWN** | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — NOT CLEAN.** Exit: inventory locations/owners/access; inspect/classify/disposition; inaccessible locations require explicit remediation owner/date or risk-acceptance decision |

## E-04 resolution log — 2026-12-19

The original E-04 unknown was narrowed into **E-04a** (repository-scoped runners/workflows) and
**E-04b** (organization-managed runners/groups and external org CI). Evidence collected:

- `gh api repos/synanton/platform/actions/runners` → `{"total_count": 0, "runners": []}`.
- All active workflows under `.github/workflows` use `runs-on: ubuntu-latest`; `self-hosted`
  occurrences = 0; full workflow Git history shows only `runs-on: ubuntu-latest`.
- Sample of 50 recent workflow runs / 145 jobs: every job had
  `runner_group_name=GitHub Actions`, `labels=ubuntu-latest`; no self-hosted runner groups observed.
- No Jenkinsfile, GitLab CI, CircleCI, Buildkite, Azure Pipelines or other external CI definitions
  found in the repository; no references in workflows/scripts/deployments/security docs.
- Homelab cluster has no runner-like namespaces/workloads (`actions-runner`, ARC, Jenkins, etc.).
- `gh api user/memberships/orgs/synanton` → `active/admin` for `andreminin`;
  `gh api orgs/synanton/members?role=admin` → `andreminin`, `lucentrix`.
- `gh api orgs/synanton/actions/runners` and `/actions/runner-groups` → **HTTP 403**: current CLI
  token scopes (`gist`, `read:org`, `repo`, `workflow`) lack `admin:org` or the runners
  fine-grained permission. Therefore org-level runner registration/assignment cannot be listed
  from this session and remains **E-04b UNKNOWN — ACCESS GAP**.

Next bounded action: an org admin (`@andreminin`/`@lucentrix`) confirms the Organization Settings →
Actions → Runners/runner groups inventory, or authorizes a narrow `admin:org`/runners read token and
records the authoritative API output. If empty, update E-04b to **VERIFIED-NO-CAPTURE** with
reviewer/date; if non-empty, inspect each runner/group owner, host, workspace/storage and capture
artifacts before classification/disposition.

## Acceptance gate for #830

The inventory is **not complete** and downstream controls must not be designed/started until:

1. Every known environment and storage location in this matrix has an owner, reviewer, evidence
   source/date, access limitations, data classification and artifact disposition.
2. Every unreadable, inaccessible or historically unlogged location has an explicit remediation
   action or risk-acceptance decision with an owner and date.
3. Historical capture capability and residual artifacts are accounted for in every environment
   (verified absent, located/dispositioned, or explicitly unknown with owner/action).
4. Only then are KMS/encryption-at-rest, durable read/export/replay/disposition audit,
   retention-exception decisions, and scheduled 30/90-day retention designed and implemented.

The #1109 structural gate remains unchanged. This matrix does not authorize enabling capture in any
unknown scope or in a scope containing tenant data.

## Change-control / re-inventory

- Update this matrix and #830 on every new environment, extraction deployment, capture-related
  configuration change, or quarterly review.
- A row cannot move from **UNKNOWN** or **INSPECTED-GAPS-OPEN** to a clean/verified state without
  evidence and reviewer record; an inaccessible row stays unknown until remediation or explicit
  risk acceptance is recorded.
- Owners may delegate evidence collection, but accountability remains with the named row owner and
  the #830 inventory owner (`@andreminin`).
