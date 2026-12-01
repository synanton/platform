# Luna Prompt-v2 Offline Readiness Gate

**Status:** PASS
**Provider calls:** 0

## Checks

| Check | Result |
|---|---|
| full_token_nodes | True |
| reject_singular_inside_plural | True |
| reject_message_inside_messages | True |
| exact_unicode_no_normalization | True |
| combined_overlap_rejected | True |
| heading_body_independent | True |
| representative_under_enumerates | True |
| complete_recall | True |
| complete_additional_recall | True |
| complete_type_accuracy | True |
| complete_evidence_resolution | True |
| complete_no_false_positives | True |
| binder_resolves_complete_fixture | True |
| binder_rejects_invalid_quote | True |
| prompt_digest_pinned | True |
| approval_boundary_fails_closed | True |

## Pins

| Pin | Value |
|---|---|
| promptDigest | `sha256:3dd9412bc9bbff63ea25e6002416a6872980bd21e63a58ab0247a0749dc79f63` |
| schemaDigest | `sha256:c339e91ff988075754ee159139e2194d118214078cb35c95673ae9037fe85475` |
| surfacePolicyVersion | `gold-v2-exact-surface-v1` |
| goldDatasetDigest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| evaluatorVersion | `layered-occurrence-v1` |
| binderVersion | `contextual-v1` |

No inference, provider spend, GPU, K8S, V6-A/V6-B, or Gold mutation.
