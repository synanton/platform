# Luna V3 Four-Part Error Attribution

**Gold digest:** `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916`
**Run:** `evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-gpt-6-luna-prompt-v2-8k`
**Provider calls for this analysis:** 0

## Summary

| Metric | Value |
|---|---:|
| Additional-occurrence omissions | 13 |
| Unmatched resolved candidates | 51 |
| Unmatched categories | {'UNANNOTATED_FULL_TOKEN': 36, 'OVERLAPS_GOLD': 15} |
| Type errors | 3 |
| Evidence failures | 4 |
| Evidence failure categories | {'CASE_MISMATCH': 3, 'REPEATED_QUOTE': 1} |

## 1. Occurrence omissions

| Surface | Type | Span | Line | Same-surface elsewhere | Overlapping resolved | Context |
|---|---|---|---:|---|---|---|
| `node` | Concept | 659–663 | 8 | yes | yes | unication\n1.1 Distributed Systems\nA **distributed system** is a collection of independent computing [node]s that communicate to coordinate work. The nodes do not share one physical memory space.\n1.2 Definit |
| `node` | Concept | 706–710 | 8 | yes | yes | ed system** is a collection of independent computing nodes that communicate to coordinate work. The [node]s do not share one physical memory space.\n1.2 Definition: Node\nA **node** is an independent computin |
| `node` | Concept | 986–990 | 12 | yes | yes |  software process.\n1.3 Definition: Message\nA **message** is a unit of information exchanged between [node]s. Message passing is the communication mechanism used by the nodes in this primer.\nA node sends a m |
| `node` | Concept | 1052–1056 | 12 | yes | yes |  of information exchanged between nodes. Message passing is the communication mechanism used by the [node]s in this primer.\nA node sends a message to another node. The receiving node processes the message a |
| `node` | Concept | 1537–1541 | 18 | yes | yes | ter 2: Coordination and Reliability\n2.1 Consensus\n**Consensus** is a process through which multiple [node]s agree on a value or decision. Consensus protocols help coordinate replicated state.\n2.2 Raft\n**Raf |
| `node` | Concept | 1766–1770 | 20 | yes | yes | thm. It uses leader election and log replication to coordinate a replicated log among participating [node]s.\n2.3 Replicated Log\nA **replicated log** is an ordered sequence of entries maintained across multi |
| `node` | Concept | 1874–1878 | 22 | yes | yes | .3 Replicated Log\nA **replicated log** is an ordered sequence of entries maintained across multiple [node]s. In the Raft example, log replication helps participating nodes converge on the same sequence of c |
| `node` | Concept | 1938–1942 | 22 | yes | yes |  entries maintained across multiple nodes. In the Raft example, log replication helps participating [node]s converge on the same sequence of committed entries.\n2.4 Fault Tolerance\n**Fault tolerance** is the |
| `node` | Concept | 2384–2388 | 29 | yes | yes | ription \|\n\|---\|---\|\n\| Node \| An independent participant \|\n\| Message \| Information exchanged between [node]s \|\n\| RPC \| Remote Procedure Call \|\n\| Consensus \| Agreement on a value or decision \|\n\| Raft \| A cons |
| `message` | Concept | 2756–2763 | 38 | yes | yes | mple\nnode-a -> message -> node-b\nnode-b -> response -> node-a\nThe arrows in this example illustrate [message] flow; they are not additional domain entities or ontology predicates. |
| `RPC` | Concept | 1331–1334 | 15 | yes | no |  a mechanism that lets one process invoke an operation exposed by another process. In this fixture, [RPC] is a communication mechanism; the acronym must not be extracted from the metadata comments above.\nC |
| `Consensus` | Concept | 1489–1498 | 18 | yes | no | extracted from the metadata comments above.\nChapter 2: Coordination and Reliability\n2.1 Consensus\n**[Consensus]** is a process through which multiple nodes agree on a value or decision. Consensus protocols help  |
| `Consensus` | Concept | 1573–1582 | 18 | yes | yes | 2.1 Consensus\n**Consensus** is a process through which multiple nodes agree on a value or decision. [Consensus] protocols help coordinate replicated state.\n2.2 Raft\n**Raft** is a consensus algorithm. It uses lea |

## 2. Unmatched resolved candidates

These are unscored against the limited Gold inventory, not confirmed false positives.

| Text | Type | Span | Category | Overlapping Gold |
|---|---|---|---|---|
| `Distributed Systems` | Concept | 0–19 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 659–664 | OVERLAPS_GOLD | node[POSITIVE] |
| `nodes` | Concept | 706–711 | OVERLAPS_GOLD | node[POSITIVE] |
| `Node` | Concept | 768–772 | UNANNOTATED_FULL_TOKEN | — |
| `Message` | Concept | 921–928 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 986–991 | OVERLAPS_GOLD | node[POSITIVE] |
| `nodes` | Concept | 1052–1057 | OVERLAPS_GOLD | node[POSITIVE] |
| `response` | Concept | 1170–1178 | UNANNOTATED_FULL_TOKEN | — |
| `process` | Concept | 1258–1265 | UNANNOTATED_FULL_TOKEN | — |
| `operation` | Concept | 1276–1285 | UNANNOTATED_FULL_TOKEN | — |
| `process` | Concept | 1305–1312 | UNANNOTATED_FULL_TOKEN | — |
| `communication mechanism` | Concept | 1340–1363 | UNANNOTATED_FULL_TOKEN | — |
| `Coordination` | Concept | 1444–1456 | UNANNOTATED_FULL_TOKEN | — |
| `Reliability` | Concept | 1461–1472 | UNANNOTATED_FULL_TOKEN | — |
| `process` | Concept | 1506–1513 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 1537–1542 | OVERLAPS_GOLD | node[POSITIVE] |
| `value` | Concept | 1554–1559 | UNANNOTATED_FULL_TOKEN | — |
| `decision` | Concept | 1563–1571 | UNANNOTATED_FULL_TOKEN | — |
| `Consensus protocols` | Algorithm | 1573–1592 | OVERLAPS_GOLD | Consensus[POSITIVE] |
| `replicated state` | Concept | 1609–1625 | UNANNOTATED_FULL_TOKEN | — |
| `consensus algorithm` | Algorithm | 1650–1669 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 1766–1771 | OVERLAPS_GOLD | node[POSITIVE] |
| `Replicated Log` | Concept | 1777–1791 | UNANNOTATED_FULL_TOKEN | — |
| `sequence` | Concept | 1827–1835 | UNANNOTATED_FULL_TOKEN | — |
| `entries` | Concept | 1839–1846 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 1874–1879 | OVERLAPS_GOLD | node[POSITIVE] |
| `nodes` | Concept | 1938–1943 | OVERLAPS_GOLD | node[POSITIVE] |
| `sequence` | Concept | 1965–1973 | UNANNOTATED_FULL_TOKEN | — |
| `entries` | Concept | 1987–1994 | UNANNOTATED_FULL_TOKEN | — |
| `Fault Tolerance` | Concept | 2000–2015 | UNANNOTATED_FULL_TOKEN | — |
| `system` | Concept | 2056–2062 | UNANNOTATED_FULL_TOKEN | — |
| `service` | Concept | 2098–2105 | UNANNOTATED_FULL_TOKEN | — |
| `failures` | Concept | 2114–2122 | UNANNOTATED_FULL_TOKEN | — |
| `components` | Concept | 2131–2141 | UNANNOTATED_FULL_TOKEN | — |
| `Replication` | Concept | 2143–2154 | UNANNOTATED_FULL_TOKEN | — |
| `replication` | Concept | 2194–2205 | UNANNOTATED_FULL_TOKEN | — |
| `participant` | Concept | 2328–2339 | UNANNOTATED_FULL_TOKEN | — |
| `nodes` | Concept | 2384–2389 | OVERLAPS_GOLD | node[POSITIVE] |
| `Remote Procedure Call` | Concept | 2400–2421 | UNANNOTATED_FULL_TOKEN | — |
| `decision` | Concept | 2462–2470 | UNANNOTATED_FULL_TOKEN | — |
| `consensus algorithm` | Algorithm | 2484–2503 | UNANNOTATED_FULL_TOKEN | — |
| `sequence` | Concept | 2536–2544 | UNANNOTATED_FULL_TOKEN | — |
| `entries` | Concept | 2559–2566 | UNANNOTATED_FULL_TOKEN | — |
| `service` | Concept | 2599–2606 | UNANNOTATED_FULL_TOKEN | — |
| `component failures` | Concept | 2615–2633 | UNANNOTATED_FULL_TOKEN | — |
| `node-a` | Concept | 2661–2667 | OVERLAPS_GOLD | node[OUT_OF_SCOPE] |
| `node-b` | Concept | 2682–2688 | OVERLAPS_GOLD | node[OUT_OF_SCOPE] |
| `node-b` | Concept | 2689–2695 | OVERLAPS_GOLD | node[OUT_OF_SCOPE] |
| `response` | Concept | 2699–2707 | UNANNOTATED_FULL_TOKEN | — |
| `node-a` | Concept | 2711–2717 | OVERLAPS_GOLD | node[OUT_OF_SCOPE] |
| `message flow` | Concept | 2756–2768 | OVERLAPS_GOLD | message[POSITIVE] |

## 3. Type errors

| Surface | Gold type | Model types | Span | Context |
|---|---|---|---|---|
| `leader election` | Concept | Algorithm | 1679–1694 | sus protocols help coordinate replicated state.\n2.2 Raft\n**Raft** is a consensus algorithm. It uses [leader election] and log replication to coordinate a replicated log among participating nodes.\n2.3 Replicated Log\nA  |
| `log replication` | Concept | Algorithm | 1699–1714 | oordinate replicated state.\n2.2 Raft\n**Raft** is a consensus algorithm. It uses leader election and [log replication] to coordinate a replicated log among participating nodes.\n2.3 Replicated Log\nA **replicated log** i |
| `log replication` | Concept | Algorithm | 1902–1917 | ated log** is an ordered sequence of entries maintained across multiple nodes. In the Raft example, [log replication] helps participating nodes converge on the same sequence of committed entries.\n2.4 Fault Tolerance\n* |

## 4. Evidence failures

| Text | Type | Status | Category | Quote | Reason |
|---|---|---|---|---|---|
| `consensus` | Concept | TEXT_NOT_IN_QUOTE | CASE_MISMATCH | **Consensus** is a process | target text does not occur inside evidence_quote |
| `information` | Concept | TEXT_NOT_IN_QUOTE | CASE_MISMATCH | Information exchanged between nodes | target text does not occur inside evidence_quote |
| `agreement` | Concept | TEXT_NOT_IN_QUOTE | CASE_MISMATCH | Agreement on a value or decision | target text does not occur inside evidence_quote |
| `value` | Concept | AMBIGUOUS | REPEATED_QUOTE | on a value or decision | evidence_quote occurs more than once in the referenced chunk |

This analysis reads frozen artifacts only; no provider calls and no Gold changes.
