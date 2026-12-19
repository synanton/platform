---
title: "Next-Cycle Priority Roadmap"
status: "current"
last_reviewed: "2026-12-19"
---

# Next-Cycle Priority Roadmap

**Purpose:** Authoritative implementation priority order after the SCEP parser-boundary and compliance-cascade milestones.
**Baseline:** merged `main` after PR #1121 (`87116c11`).
**Scope:** Platform engineering priorities; this document records dependencies and exit criteria, not new authorization beyond the linked issues.

## Priority order

| Priority | Workstream | Main deliverable | Exit condition | Status |
|---|---|---|---|---|
| **P0** | [#830 — Capture governance](https://github.com/synanton/platform/issues/830) | Historical capture inventory, then KMS/encryption, durable access/disposition audit, and retention-exception controls | Every relevant environment/scope is classified; historical artifacts are accounted for or governed; required controls are implemented and verified; unknown environments/data remain treated as tenant-bearing; the structural gate is not relaxed before verification | Open — #1109 gate merged (`35a813de`); inventory/controls pending |
| **P1** | [#842 — Integration acceptance](https://github.com/synanton/platform/issues/842) | Incorporate #1108 cascade/retry evidence; real Docker forced-failure and timeout cleanup verification | All acceptance checks pass or remaining limitations are explicitly documented; evidence recorded on the issue. Broader Docker policy follows in #839 | **Done** — closed 2026-12-19 (#1108 evidence + #1110 test, `b9de2415`) |
| **P2** | [#827](https://github.com/synanton/platform/issues/827) → [#832](https://github.com/synanton/platform/issues/832) — Schema compiler | Finalized schema-compiler contract, then deterministic compiler | Canonical inputs, diagnostics, deterministic outputs, and digest-transition semantics are agreed in #827 before compiler behavior is defined; reproducible compilation/diagnostics and verified digest transitions under #832 | **Done** — #827 closed (`a0a964d5`); #832 closed via PR #1120 (`27673b0e`); golden IT Books v1 digest `ba9273832d7f4420852a0d7ae7eb2813c81387035a4fc84afc97e303fa277043` |
| **P3** | [#895](https://github.com/synanton/platform/issues/895) → [#896](https://github.com/synanton/platform/issues/896) / [#1079](https://github.com/synanton/platform/issues/1079) — Ontology and project lifecycle | Completed draft-to-immutable-release lifecycle, then project-aware bindings and compatibility fixtures | Mutable authoring is separated from immutable published state; published artifacts and project bindings resolve explicit revisions and verified manifest snapshots, never mutable active-version aliases; authorization boundaries hold | Open — #895 completed via PR #1121 (`87116c11`); #896 full binding scopes/precedence/API and #1079 compatibility/migration evidence + representative fixtures remain |
| **P4** | [#888 — Deployed demo acceptance](https://github.com/synanton/platform/issues/888) | End-to-end deployed user journey | A real deployment demonstrates the intended workflow; environment access is available and the result is recorded | Open — deployed-environment access/prerequisites apply |
| **P5** | [#936 — Controlled ingestion benchmark](https://github.com/synanton/platform/issues/936) | Integrated pipeline benchmark | Results are reproducible from versioned datasets, configurations, and outputs; existing frozen research baselines and Ontony genealogy evaluation artifacts are not silently modified | Open |

## Dependencies and execution rules

1. **#830 starts with inventory, not KMS implementation.** Determine which environments have ever run extraction, whether tenant data could have been captured, where historical artifacts are stored, and whether residual/unknown files or incomplete deletion records exist. Unknown environments and unknown data classifications remain treated as potentially tenant-bearing. Keep the #1109 structural gate (`CaptureGovernanceGate`, merge `35a813de`) in place throughout; no capture expansion or gate relaxation may depend on inventory progress.
2. **#842 incorporated existing evidence rather than repeating it.** The seven-record-type cascade and retry checks were accepted from #1108 (`05122383`); the remaining real Docker forced-failure and timeout cleanup verification landed in #1110 (`b9de2415`). Broader Docker lifecycle policy remains in [#839](https://github.com/synanton/platform/issues/839) and follows #842.
3. **#827 → #832 contract before compiler.** The #827 contract is merged/closed (PR #1118, `a0a964d5`) and #832 is closed after PR #1120 (`27673b0e`). Any future compiler behavior change must either conform to that contract or return to a reviewed contract change; do not reopen #832 implicitly.
4. **#895 / #896 / #1079 converge on immutable lifecycle semantics.** #895 is complete after PR #1121 (`87116c11`): draft import, exact-snapshot validation, immutable validated publication, tenant-scoped inspection, and canonical JSON export. Next is #896 (full binding scopes, precedence, API behavior selecting an exact immutable ProjectRelease and contained ontology-module release) and #1079 (compatibility/migration assessment and representative fixtures). Publication never activates or changes defaults; bindings resolve explicit revisions with verified manifest snapshots, not mutable active-version aliases.
5. **#936 stays independent of frozen research baselines.** Use versioned datasets, evaluation configurations, and outputs; never silently change existing frozen evaluation artifacts or Ontony genealogy baselines to accommodate integrated-pipeline experiments.
6. **Limited parallelism is allowed between #830 and #842 only with separate ownership.** #830 inventory/security-control design and #842 integration acceptance/Docker failure-path testing may proceed in parallel; no capture expansion or structural-gate relaxation may depend on that parallelism. (After #842 closure, its remaining Docker follow-up is #839.)

## Current decisions

- Capture remains disabled/fail-closed for tenant-data-capable scopes until all controls required by #830 are verified.
- The closed SCEP milestones (#947, #948, #949), compliance cascade (#845), structural capture gate (#1109), integration acceptance (#842), schema compiler (#827/#832), and ontology draft lifecycle (#895) are not active backlog items.
- Publication creates an immutable release but does not implicitly activate it or change active/default selections; selection and activation remain separate, explicitly authorized operations.
- #839 remains the follow-up home for the broader Docker lifecycle policy (resource inventory, local cleanup, fixture timeouts, port allocation).
